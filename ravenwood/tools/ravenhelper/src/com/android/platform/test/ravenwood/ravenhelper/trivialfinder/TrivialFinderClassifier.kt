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
 * Classifier engine that evaluates analyzed bytecode against tier criteria.
 *
 * Assigns each candidate class to a progressive tier (Tier 0 to Tier 5) based on
 * native methods, <clinit> safety, curated foundational allowlists, and existing
 * Ravenwood API baselines.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import java.io.File

enum class CandidateTier(val level: Int, val title: String) {
    TIER_0(0, "Tier 0: Pure Java Leaf (Standard lib only)"),
    TIER_1(1, "Tier 1: Foundational Android Core (Parcel, Collections, Utils, Rect, Uri)"),
    TIER_2(2, "Tier 2: Full Ravenwood Supported API Baseline"),
    TIER_3(3, "Tier 3: Self-Contained Candidate Cluster"),
    UNSUPPORTED(-1, "Unsupported / Non-Candidate (Native methods, unsafe <clinit>, or unresolved dependencies)");

    companion object {
        fun fromLevel(level: Int): CandidateTier {
            return values().firstOrNull { it.level == level } ?: UNSUPPORTED
        }
    }
}

data class ClassClassification(
    val internalName: String,
    val dotName: String,
    val tier: CandidateTier,
    val allDependencies: Set<String>,
    val unsupportedDependencies: Set<String>,
    val isAlreadyKept: Boolean,
    val hasNativeMethods: Boolean,
    val hasUnsafeClinit: Boolean,
    val isException: Boolean = false,
    val isAnnotation: Boolean = false,
    val isTopLevelUnsupported: Boolean = false,
    val isAnonymousOrSynthetic: Boolean = false,
)

class TrivialFinderClassifier(
    private val supportedApisCsvFile: File? = null,
) {

    private val alreadyKeptClasses: Set<String> by lazy { loadKeptClasses() }

    fun classify(analyses: Collection<ClassAnalysisResult>): List<ClassClassification> {
        val analysisMap = analyses.associateBy { it.internalName }
        val moduleClasses = analyses.map { it.internalName }.toSet()

        // First pass: classify Tiers 0, 1, 2, or mark as UNSUPPORTED
        val firstPass = analyses.associate { analysis ->
            val internalName = analysis.internalName
            val dotName = internalName.replace('/', '.')
            val isKept = isClassAlreadyKept(internalName, dotName)
            val isAnon = isAnonymousOrSyntheticName(internalName)

            if (analysis.isAnnotation || analysis.hasNativeMethods || analysis.hasUnsafeClinit) {
                return@associate internalName to ClassClassification(
                    internalName = internalName,
                    dotName = dotName,
                    tier = CandidateTier.UNSUPPORTED,
                    allDependencies = analysis.referencedClasses,
                    unsupportedDependencies = analysis.referencedClasses,
                    isAlreadyKept = isKept,
                    hasNativeMethods = analysis.hasNativeMethods,
                    hasUnsafeClinit = analysis.hasUnsafeClinit,
                    isException = analysis.isException,
                    isAnnotation = analysis.isAnnotation,
                    isAnonymousOrSynthetic = isAnon,
                )
            }

            // Filter dependencies excluding self and inner class relatives
            val externalDeps = analysis.referencedClasses.filterNot { dep ->
                isSameClassFamily(internalName, dep)
            }.toSet()

            // Check Tier 0
            val nonStandardDeps = externalDeps.filterNot { FoundationalCoreAllowlist.isStandardJavaOrKotlin(it) }.toSet()
            if (nonStandardDeps.isEmpty()) {
                return@associate internalName to ClassClassification(
                    internalName = internalName,
                    dotName = dotName,
                    tier = CandidateTier.TIER_0,
                    allDependencies = externalDeps,
                    unsupportedDependencies = emptySet(),
                    isAlreadyKept = isKept,
                    hasNativeMethods = false,
                    hasUnsafeClinit = false,
                    isException = analysis.isException,
                    isAnonymousOrSynthetic = isAnon,
                )
            }

            // Check Tier 1
            val nonFoundationalDeps = externalDeps.filterNot { FoundationalCoreAllowlist.isFoundationalCore(it) }.toSet()
            if (nonFoundationalDeps.isEmpty()) {
                return@associate internalName to ClassClassification(
                    internalName = internalName,
                    dotName = dotName,
                    tier = CandidateTier.TIER_1,
                    allDependencies = externalDeps,
                    unsupportedDependencies = emptySet(),
                    isAlreadyKept = isKept,
                    hasNativeMethods = false,
                    hasUnsafeClinit = false,
                    isException = analysis.isException,
                    isAnonymousOrSynthetic = isAnon,
                )
            }

            // Check Tier 2
            val nonCsvDeps = externalDeps.filterNot { dep ->
                FoundationalCoreAllowlist.isFoundationalCore(dep) || isSupportedInCsv(dep)
            }.toSet()

            if (nonCsvDeps.isEmpty()) {
                return@associate internalName to ClassClassification(
                    internalName = internalName,
                    dotName = dotName,
                    tier = CandidateTier.TIER_2,
                    allDependencies = externalDeps,
                    unsupportedDependencies = emptySet(),
                    isAlreadyKept = isKept,
                    hasNativeMethods = false,
                    hasUnsafeClinit = false,
                    isException = analysis.isException,
                    isAnonymousOrSynthetic = isAnon,
                )
            }

            // Remaining candidates go to cluster / fallback evaluation
            internalName to ClassClassification(
                internalName = internalName,
                dotName = dotName,
                tier = CandidateTier.UNSUPPORTED,
                allDependencies = externalDeps,
                unsupportedDependencies = nonCsvDeps,
                isAlreadyKept = isKept,
                hasNativeMethods = false,
                hasUnsafeClinit = false,
                isException = analysis.isException,
                isAnonymousOrSynthetic = isAnon,
            )
        }.toMutableMap()

        // Second pass: detect self-contained candidate clusters (Tier 3)
        resolveClusters(firstPass, analysisMap, moduleClasses)

        // Third pass: resolve nested class dependencies and propagate tier constraints
        resolveNestedClassTiers(firstPass)

        return firstPass.values.sortedWith(
            compareBy<ClassClassification> {
                if (it.tier.level < 0) Int.MAX_VALUE else it.tier.level
            }.thenBy { it.dotName }
        )
    }

    private fun resolveNestedClassTiers(
        classifications: MutableMap<String, ClassClassification>,
    ) {
        // 1. Check each class for nested descendants and promote tier or mark unsupported
        for ((internalName, item) in classifications.entries.toList()) {
            val nestedDescendants = classifications.values.filter { other ->
                other.internalName.startsWith("$internalName$") && !other.isAnnotation
            }
            if (nestedDescendants.isNotEmpty()) {
                if (item.tier == CandidateTier.UNSUPPORTED) {
                    continue
                }
                val hasUnsupportedNested = nestedDescendants.any { it.tier == CandidateTier.UNSUPPORTED }
                if (hasUnsupportedNested) {
                    classifications[internalName] = item.copy(
                        tier = CandidateTier.UNSUPPORTED,
                    )
                } else {
                    val maxTierLevel = maxOf(
                        item.tier.level,
                        nestedDescendants.maxOf { it.tier.level },
                    )
                    val newTier = CandidateTier.fromLevel(maxTierLevel)
                    if (newTier != item.tier) {
                        classifications[internalName] = item.copy(tier = newTier)
                    }
                }
            }
        }

        // 2. Mark isTopLevelUnsupported on nested classes whose top-level enclosing class is unsupported
        for ((internalName, item) in classifications.entries.toList()) {
            val topLevelUnsupported = isTopLevelUnsupported(internalName, classifications)
            if (topLevelUnsupported != item.isTopLevelUnsupported) {
                classifications[internalName] = item.copy(isTopLevelUnsupported = topLevelUnsupported)
            }
        }
    }

    private fun isTopLevelUnsupported(
        internalName: String,
        classifications: Map<String, ClassClassification>,
    ): Boolean {
        if (!internalName.contains('$')) {
            return false
        }
        val topLevelInternal = internalName.substringBefore('$')
        val topLevelDot = topLevelInternal.replace('/', '.')
        if (isClassAlreadyKept(topLevelInternal, topLevelDot)) {
            return false
        }
        val topLevelClassification = classifications[topLevelInternal] ?: return true
        return topLevelClassification.tier == CandidateTier.UNSUPPORTED
    }

    private fun resolveClusters(
        classifications: MutableMap<String, ClassClassification>,
        analysisMap: Map<String, ClassAnalysisResult>,
        moduleClasses: Set<String>,
    ) {
        // Collect safe set (Tier 0, Tier 1, Tier 2 candidates and foundational classes)
        val safeClasses = classifications.values
            .filter { it.tier.level in 0..CandidateTier.TIER_2.level }
            .map { it.internalName }
            .toMutableSet()

        // Candidates eligible for cluster membership (UNSUPPORTED with no native methods/unsafe clinit)
        val clusterCandidates = classifications.values
            .filter { it.tier == CandidateTier.UNSUPPORTED && !it.hasNativeMethods && !it.hasUnsafeClinit }
            .map { it.internalName }
            .toMutableSet()

        // Iteratively prune candidates whose external dependencies are not satisfied
        var changed = true
        while (changed) {
            changed = false
            val iterator = clusterCandidates.iterator()
            while (iterator.hasNext()) {
                val candidateName = iterator.next()
                val item = classifications[candidateName] ?: continue

                val hasInvalidDep = item.allDependencies.any { dep ->
                    !FoundationalCoreAllowlist.isFoundationalCore(dep) &&
                            !isSupportedInCsv(dep) &&
                            dep !in safeClasses &&
                            dep !in clusterCandidates &&
                            !isSameClassFamily(candidateName, dep)
                }

                if (hasInvalidDep) {
                    iterator.remove()
                    changed = true
                }
            }
        }

        // Promote all remaining candidates in the closed cluster to Tier 3
        for (candidateName in clusterCandidates) {
            val item = classifications[candidateName] ?: continue
            classifications[candidateName] = item.copy(
                tier = CandidateTier.TIER_3,
                unsupportedDependencies = emptySet()
            )
        }
    }

    companion object {
        fun isAnonymousOrSyntheticName(internalName: String): Boolean {
            val simpleName = internalName.substringAfterLast('/')
            if (simpleName.contains("\$\$ExternalSynthetic") || simpleName.contains("\$\$Lambda")) {
                return true
            }
            val parts = simpleName.split('$')
            return parts.drop(1).any { it.isNotEmpty() && it.first().isDigit() }
        }
    }

    private fun isSameClassFamily(a: String, b: String): Boolean {
        if (a == b) return true
        val baseA = a.substringBefore('$')
        val baseB = b.substringBefore('$')
        return baseA == baseB
    }

    private fun isClassAlreadyKept(internalName: String, dotName: String): Boolean {
        if (internalName in alreadyKeptClasses || dotName in alreadyKeptClasses) {
            return true
        }
        var outer = internalName
        while (outer.contains('$')) {
            outer = outer.substringBeforeLast('$')
            if (outer in alreadyKeptClasses || outer.replace('/', '.') in alreadyKeptClasses) {
                return true
            }
        }
        return false
    }

    private fun isSupportedInCsv(internalName: String): Boolean {
        if (alreadyKeptClasses.isEmpty()) return false
        val dotName = internalName.replace('/', '.')
        return internalName in alreadyKeptClasses || dotName in alreadyKeptClasses
    }

    private fun loadKeptClasses(): Set<String> {
        val result = mutableSetOf<String>()
        val csv = supportedApisCsvFile ?: return result
        if (!csv.exists()) return result

        csv.forEachLine { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("PackageName") || trimmed.startsWith("\"PackageName\"")) {
                return@forEachLine
            }
            val parts = trimmed.split(',')
            if (parts.size >= 8) {
                val pkg = parts[0].trim().trim('"')
                val cls = parts[1].trim().trim('"')
                val inherited = parts[2].trim().trim('"')
                val declareClass = parts[3].trim().trim('"')
                val supported = parts[6].trim().trim('"')
                val policy = parts[7].trim().trim('"')

                if (supported == "1" || policy.equals("Keep", ignoreCase = true) || policy.equals("KeepClass", ignoreCase = true)) {
                    if (declareClass.isNotEmpty()) {
                        result.add(declareClass)
                        result.add(declareClass.replace('.', '/'))
                    }
                    val fullDotName = if (pkg.isEmpty()) cls else "$pkg.$cls"
                    if (inherited == "0" && fullDotName.isNotEmpty()) {
                        result.add(fullDotName)
                        result.add(fullDotName.replace('.', '/'))
                    }
                }
            }
        }
        return result
    }
}
