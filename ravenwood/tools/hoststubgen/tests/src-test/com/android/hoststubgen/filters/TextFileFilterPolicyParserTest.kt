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
package com.android.hoststubgen.filters

import com.android.hoststubgen.ParseException
import com.android.hoststubgen.asm.ClassNodes
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.StringReader

class TextFileFilterPolicyParserTest {
    private class TestPolicyProcessor : PolicyFileProcessor {
        val classStartCalls = mutableListOf<String>()
        val classEndCalls = mutableListOf<String>()
        val simpleMethodCalls = mutableListOf<String>()
        val specialClassLogCalls = mutableListOf<String>()
        val subclassLogCalls = mutableListOf<String>()

        override fun onPackage(name: String, policy: FilterPolicyWithReason) {}
        override fun onPackageLog(packageName: String) {}
        override fun onRename(pattern: java.util.regex.Pattern, prefix: String) {}
        override fun onClassStart(className: String, explicitClassStart: Boolean) {
            classStartCalls.add("$className | explicit=$explicitClassStart")
        }
        override fun onSimpleClassPolicy(className: String, policy: FilterPolicyWithReason) {}
        override fun onClassEnd(className: String) {
            classEndCalls.add(className)
        }
        override fun onSubClassPolicy(superClassName: String, policy: FilterPolicyWithReason) {}
        override fun onSubClassLog(superClassName: String) {
            subclassLogCalls.add(superClassName)
        }
        override fun onRedirectionClass(fromClassName: String, toClassName: String) {}
        override fun onClassLoadHook(className: String, callback: String) {}
        override fun onSpecialClassPolicy(type: SpecialClass, policy: FilterPolicyWithReason) {}
        override fun onSpecialClassLog(type: SpecialClass) {
            specialClassLogCalls.add(type.name)
        }
        override fun onClassLog(className: String) {}
        override fun onField(className: String, fieldName: String, policy: FilterPolicyWithReason) {}
        override fun onSimpleMethodPolicy(
            className: String,
            methodName: String,
            methodDesc: String,
            policy: FilterPolicyWithReason,
        ) {
            simpleMethodCalls.add("$className | $methodName | $methodDesc | ${policy.policy.policyStringOrPrefix}")
        }
        override fun onMethodInClassReplace(
            className: String,
            methodName: String,
            methodDesc: String,
            targetName: String,
            policy: FilterPolicyWithReason,
        ) {}
        override fun onMethodOutClassReplace(
            className: String,
            methodName: String,
            methodDesc: String,
            replaceSpec: MethodCallReplaceSpec,
        ) {}
        override fun onMethodLog(className: String, methodName: String, descriptor: String) {}
    }

    @Test
    fun testSignatureDirectiveParsing() {
        val input = """
            s android.app.ActionBar.onDestroy
            sig android.app.ActionBar${'$'}LayoutParams.<init>(II)V keep
            signature android.app.Activity.<clinit>()V throw
            s android.app.Activity.<init>()V
            c android.view.inputmethod.BaseInputConnection
                m <init> keep
        """.trimIndent()

        val parser = TextFileFilterPolicyParser()
        val processor = TestPolicyProcessor()
        parser.parse(StringReader(input), "test-input", processor)

        assertThat(processor.classStartCalls).containsExactly(
            "android.app.ActionBar | explicit=false",
            "android.app.ActionBar\$LayoutParams | explicit=false",
            "android.app.Activity | explicit=false",
            "android.app.Activity | explicit=false",
            "android.view.inputmethod.BaseInputConnection | explicit=true",
        ).inOrder()

        assertThat(processor.classEndCalls).containsExactly(
            "android.app.ActionBar",
            "android.app.ActionBar\$LayoutParams",
            "android.app.Activity",
            "android.app.Activity",
            "android.view.inputmethod.BaseInputConnection",
        ).inOrder()

        assertThat(processor.simpleMethodCalls).containsExactly(
            "android.app.ActionBar | onDestroy | * | keep",
            "android.app.ActionBar\$LayoutParams | <init> | (II)V | keep",
            "android.app.Activity | <clinit> | ()V | throw",
            "android.app.Activity | <init> | ()V | keep",
            "android.view.inputmethod.BaseInputConnection | <init> | * | keep",
        ).inOrder()
    }

    @Test
    fun testMethodDirectiveWithCombinedSignatureParsing() {
        val input = """
            class android.app.ActionBar
                method setResizeClip(Z)V keep
                method foo(Ljava/lang/String;)V remove
                method bar keep
        """.trimIndent()

        val parser = TextFileFilterPolicyParser()
        val processor = TestPolicyProcessor()
        parser.parse(StringReader(input), "test-input", processor)

        assertThat(processor.simpleMethodCalls).containsExactly(
            "android.app.ActionBar | setResizeClip | (Z)V | keep",
            "android.app.ActionBar | foo | (Ljava/lang/String;)V | remove",
            "android.app.ActionBar | bar | * | keep",
        ).inOrder()
    }

    @Test
    fun testSpecialAndSubclassLogDirectivesParsing() {
        val input = """
            c :aidl log
            c :sysprops log
            c *android.view.View log
        """.trimIndent()

        val parser = TextFileFilterPolicyParser()
        val processor = TestPolicyProcessor()
        parser.parse(StringReader(input), "test-input", processor)

        assertThat(processor.specialClassLogCalls).containsExactly("Aidl", "Sysprops").inOrder()
        assertThat(processor.subclassLogCalls).containsExactly("android.view.View").inOrder()
    }

    @Test
    fun testTextPolicySpecEquality() {
        val classSpec1 = TextPolicySpec("android.app.Activity")
        val classSpec2 = TextPolicySpec("android/app/Activity")
        assertThat(classSpec1).isEqualTo(classSpec2)
        assertThat(classSpec1.hashCode()).isEqualTo(classSpec2.hashCode())

        val fieldSpec1 = TextPolicySpec("android.os.Build", "TYPE")
        val fieldSpec2 = TextPolicySpec("android/os/Build", "TYPE")
        assertThat(fieldSpec1).isEqualTo(fieldSpec2)

        val methodSpec1 =
            TextPolicySpec("android.app.Activity", "onCreate", "(Landroid/os/Bundle;)V")
        val methodSpec2 =
            TextPolicySpec("android/app/Activity", "onCreate", "(Landroid/os/Bundle;)V")
        assertThat(methodSpec1).isEqualTo(methodSpec2)
    }

    @Test
    fun testDuplicatePackagePolicy() {
        val input = """
            package android.view keep
            package android.view remove
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }

    @Test
    fun testDuplicateClassPolicy() {
        val input = """
            class android.view.View keep
            class android.view.View remove
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }

    @Test
    fun testDuplicateMethodPolicy() {
        val input = """
            class android.view.View
                method foo()V keep
                method foo()V remove
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }

    @Test
    fun testDuplicateFieldPolicy() {
        val input = """
            class android.view.View
                field mField keep
                field mField remove
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }

    @Test
    fun testNonDuplicateClassBlocks() {
        val input = """
            class android.view.View
                method foo()V keep

            class android.view.View
                method bar()V keep
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        builder.parse(StringReader(input), "test-input")
    }

    @Test
    fun testDuplicateSubclassPolicy() {
        val input = """
            class *android.view.View keep
            class *android.view.View remove
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }

    @Test
    fun testDuplicateSpecialClassPolicy() {
        val specialClasses = listOf(":aidl", ":feature_flags", ":sysprops", ":r")
        for (special in specialClasses) {
            val input = """
                class $special keep
                class $special remove
            """.trimIndent()
            val builder = TextFileFilterPolicyBuilder(ClassNodes())
            org.junit.Assert.assertThrows(ParseException::class.java) {
                builder.parse(StringReader(input), "test-input")
            }
        }
    }

    @Test
    fun testDuplicateRenameDirective() {
        val input = """
            rename android.view. foo.
            rename android.view. foo.
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }

    @Test
    fun testDuplicateInClassMethodReplacePolicy() {
        val input = """
            class android.view.View
                method foo()V keep
                method foo()V = bar keep
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }

    @Test
    fun testDuplicateOutClassMethodReplacePolicy() {
        val input = """
            class android.view.View
                method foo()V keep
                method foo()V = com.example.Helper.bar
        """.trimIndent()
        val builder = TextFileFilterPolicyBuilder(ClassNodes())
        org.junit.Assert.assertThrows(ParseException::class.java) {
            builder.parse(StringReader(input), "test-input")
        }
    }
}
