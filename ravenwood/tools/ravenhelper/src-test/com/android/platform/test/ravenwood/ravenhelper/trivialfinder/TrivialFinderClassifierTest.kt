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
 * Unit tests for TrivialFinderClassifier.
 *
 * Verifies classification into Tier 0, Tier 1, Tier 2, Tier 3, and Tier 5,
 * including policy file loading and CSV supported API matching.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class TrivialFinderClassifierTest {

    private fun createAnalysis(
        name: String,
        deps: Set<String>,
        hasNative: Boolean = false,
        hasUnsafeClinit: Boolean = false,
    ): ClassAnalysisResult {
        return ClassAnalysisResult(
            internalName = name,
            referencedClasses = deps,
            hasNativeMethods = hasNative,
            hasUnsafeClinit = hasUnsafeClinit,
            isInterface = false,
            isEnum = false,
            isAbstract = false,
        )
    }

    @Test
    fun testTier0PureJavaClassification() {
        val analysis =
            createAnalysis(
                "com/example/PureClass",
                setOf("java/lang/Object", "java/lang/String", "java/util/List")
            )
        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(analysis))

        assertThat(results).hasSize(1)
        assertThat(results.first().tier).isEqualTo(CandidateTier.TIER_0)
        assertThat(results.first().unsupportedDependencies).isEmpty()
    }

    @Test
    fun testTier1FoundationalCoreClassification() {
        val analysis = createAnalysis(
            "com/example/BundleUser",
            setOf("java/lang/Object", "android/os/Bundle", "android/util/ArraySet", "android/net/Uri")
        )
        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(analysis))

        assertThat(results).hasSize(1)
        assertThat(results.first().tier).isEqualTo(CandidateTier.TIER_1)
        assertThat(results.first().unsupportedDependencies).isEmpty()
    }

    @Test
    fun testTier2CsvSupportedClassification() {
        val tempCsv = File.createTempFile("apis", ".csv")
        tempCsv.deleteOnExit()
        tempCsv.writeText(
            """
            PackageName,ClassName,Inherited,DeclareClass,MethodName,MethodDesc,Supported,Policy,Reason,Boring,StatsLabelValue
            android.content,Intent,0,android.content.Intent,<init>,()V,1,KeepClass,Explicit,0,1
            """.trimIndent()
        )

        val analysis = createAnalysis(
            "com/example/IntentUser",
            setOf("java/lang/Object", "android/content/Intent")
        )
        val classifier = TrivialFinderClassifier(supportedApisCsvFile = tempCsv)
        val results = classifier.classify(listOf(analysis))

        assertThat(results).hasSize(1)
        assertThat(results.first().tier).isEqualTo(CandidateTier.TIER_2)
    }

    @Test
    fun testTier3ClusterClassification() {
        // Class A depends on Class B, Class B depends on java.lang.Object. Both in same module.
        val analysisA =
            createAnalysis(
                "com/example/ModuleClassA",
                setOf("java/lang/Object", "com/example/ModuleClassB")
            )
        val analysisB =
            createAnalysis(
                "com/example/ModuleClassB",
                setOf("java/lang/Object", "com/example/ModuleClassA")
            )

        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(analysisA, analysisB))

        assertThat(results).hasSize(2)
        assertThat(results.map { it.tier }).containsExactly(CandidateTier.TIER_3, CandidateTier.TIER_3)
    }

    @Test
    fun testUnsupportedNativeMethodsOrUnsafeClinit() {
        val nativeAnalysis =
            createAnalysis(
                "com/example/NativeClass",
                setOf("java/lang/Object"),
                hasNative = true
            )
        val unsafeClinitAnalysis =
            createAnalysis(
                "com/example/UnsafeClass",
                setOf("java/lang/Object"),
                hasUnsafeClinit = true
            )

        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(nativeAnalysis, unsafeClinitAnalysis))

        assertThat(results).hasSize(2)
        assertThat(results[0].tier).isEqualTo(CandidateTier.UNSUPPORTED)
        assertThat(results[1].tier).isEqualTo(CandidateTier.UNSUPPORTED)
    }

    @Test
    fun testAlreadyKeptCsvLoading() {
        val tempCsv = File.createTempFile("apis", ".csv")
        tempCsv.deleteOnExit()
        tempCsv.writeText(
            """
            PackageName,ClassName,Inherited,DeclareClass,MethodName,MethodDesc,Supported,Policy,Reason,Boring,StatsLabelValue
            com.example,AlreadyKeptClass,0,com.example.AlreadyKeptClass,<init>,()V,1,Keep,Explicit,0,1
            com.example,OuterClass${'$'}InnerClass,0,com.example.OuterClass${'$'}InnerClass,foo,()V,1,Keep,Explicit,0,1
            """.trimIndent()
        )

        val analysis1 =
            createAnalysis("com/example/AlreadyKeptClass", setOf("java/lang/Object"))
        val analysis2 =
            createAnalysis("com/example/OuterClass\$InnerClass", setOf("java/lang/Object"))
        val classifier = TrivialFinderClassifier(supportedApisCsvFile = tempCsv)
        val results = classifier.classify(listOf(analysis1, analysis2))

        assertThat(results).hasSize(2)
        assertThat(results.all { it.isAlreadyKept }).isTrue()
    }

    @Test
    fun testOuterClassKeptPropagation() {
        val tempCsv = File.createTempFile("apis", ".csv")
        tempCsv.deleteOnExit()
        tempCsv.writeText(
            """
            PackageName,ClassName,Inherited,DeclareClass,MethodName,MethodDesc,Supported,Policy,Reason,Boring,StatsLabelValue
            com.example,OuterClass,0,com.example.OuterClass,<init>,()V,1,Keep,Explicit,0,1
            """.trimIndent()
        )

        val innerAnalysis =
            createAnalysis("com/example/OuterClass\$NestedInner", setOf("java/lang/Object"))
        val classifier = TrivialFinderClassifier(supportedApisCsvFile = tempCsv)
        val results = classifier.classify(listOf(innerAnalysis))

        assertThat(results).hasSize(1)
        assertThat(results.first().isAlreadyKept).isTrue()
    }

    @Test
    fun testOuterClassTierPromotionFromNestedClass() {
        val outer = createAnalysis("com/example/Outer", setOf("java/lang/Object"))
        val nested = createAnalysis(
            "com/example/Outer\$Nested",
            setOf("java/lang/Object", "android/os/Bundle")
        )
        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(outer, nested))

        val outerResult = results.first { it.internalName == "com/example/Outer" }
        val nestedResult = results.first { it.internalName == "com/example/Outer\$Nested" }

        assertThat(outerResult.tier).isEqualTo(CandidateTier.TIER_1)
        assertThat(nestedResult.tier).isEqualTo(CandidateTier.TIER_1)
        assertThat(nestedResult.isTopLevelUnsupported).isFalse()
    }

    @Test
    fun testOuterClassUnsupportedWhenNestedClassUnsupported() {
        val outer = createAnalysis("com/example/Outer", setOf("java/lang/Object"))
        val nested = createAnalysis(
            "com/example/Outer\$Nested",
            setOf("java/lang/Object"),
            hasNative = true
        )
        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(outer, nested))

        val outerResult = results.first { it.internalName == "com/example/Outer" }
        val nestedResult = results.first { it.internalName == "com/example/Outer\$Nested" }

        assertThat(outerResult.tier).isEqualTo(CandidateTier.UNSUPPORTED)
        assertThat(nestedResult.tier).isEqualTo(CandidateTier.UNSUPPORTED)
    }

    @Test
    fun testNestedClassEmittedWhenOuterClassUnsupported() {
        val outer = createAnalysis("com/example/Outer", setOf("java/lang/Object"), hasNative = true)
        val nested = createAnalysis("com/example/Outer\$Nested", setOf("java/lang/Object"))
        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(outer, nested))

        val outerResult = results.first { it.internalName == "com/example/Outer" }
        val nestedResult = results.first { it.internalName == "com/example/Outer\$Nested" }

        assertThat(outerResult.tier).isEqualTo(CandidateTier.UNSUPPORTED)
        assertThat(nestedResult.tier).isEqualTo(CandidateTier.TIER_0)
        assertThat(nestedResult.isTopLevelUnsupported).isTrue()
    }

    @Test
    fun testNestedAnnotationDoesNotMakeOuterUnsupported() {
        val outer = createAnalysis("com/example/Outer", setOf("java/lang/Object"))
        val annotation = ClassAnalysisResult(
            internalName = "com/example/Outer\$Annotation",
            referencedClasses = setOf("java/lang/Object"),
            hasNativeMethods = false,
            hasUnsafeClinit = false,
            isInterface = true,
            isEnum = false,
            isAbstract = true,
            isAnnotation = true,
        )
        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(outer, annotation))

        val outerResult = results.first { it.internalName == "com/example/Outer" }
        assertThat(outerResult.tier).isEqualTo(CandidateTier.TIER_0)
    }

    @Test
    fun testAnonymousAndSyntheticClassDetection() {
        val outer = createAnalysis("com/example/Outer", setOf("java/lang/Object"))
        val anon = createAnalysis("com/example/Outer\$1", setOf("java/lang/Object"))
        val synth =
            createAnalysis(
                "com/example/Outer\$\$ExternalSyntheticLambda0",
                setOf("java/lang/Object"),
            )
        val namedNested =
            createAnalysis(
                "com/example/Outer\$NamedNested",
                setOf("java/lang/Object"),
            )

        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(outer, anon, synth, namedNested))

        val outerRes = results.first { it.internalName == "com/example/Outer" }
        val anonRes = results.first { it.internalName == "com/example/Outer\$1" }
        val synthRes = results.first { it.internalName == "com/example/Outer\$\$ExternalSyntheticLambda0" }
        val namedRes = results.first { it.internalName == "com/example/Outer\$NamedNested" }

        assertThat(outerRes.isAnonymousOrSynthetic).isFalse()
        assertThat(namedRes.isAnonymousOrSynthetic).isFalse()
        assertThat(anonRes.isAnonymousOrSynthetic).isTrue()
        assertThat(synthRes.isAnonymousOrSynthetic).isTrue()
    }

    @Test
    fun testAnonymousClassPropagatesUnsupportedToOuter() {
        val outer = createAnalysis("com/example/Outer", setOf("java/lang/Object"))
        val anon =
            createAnalysis(
                "com/example/Outer\$1",
                setOf("java/lang/Object"),
                hasNative = true,
            )

        val classifier = TrivialFinderClassifier()
        val results = classifier.classify(listOf(outer, anon))

        val outerRes = results.first { it.internalName == "com/example/Outer" }
        val anonRes = results.first { it.internalName == "com/example/Outer\$1" }

        assertThat(outerRes.tier).isEqualTo(CandidateTier.UNSUPPORTED)
        assertThat(anonRes.tier).isEqualTo(CandidateTier.UNSUPPORTED)
    }
}
