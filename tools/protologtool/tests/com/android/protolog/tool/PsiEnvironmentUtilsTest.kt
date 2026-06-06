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

import com.google.common.truth.Truth
import java.nio.file.Files
import org.junit.Test

class PsiEnvironmentUtilsTest {

    @Test
    fun validateLanguageIds() {
        val tempFile = Files.createTempFile("Test", ".kt").toFile()
        try {
            val uastEnv = PsiEnvironmentUtils.createEnvironment(listOf(tempFile), emptyList())

            val kotlinLang =
                com.intellij.lang.Language.findLanguageByID(PsiEnvironmentUtils.KOTLIN_LANGUAGE_ID)
            val javaLang =
                com.intellij.lang.Language.findLanguageByID(PsiEnvironmentUtils.JAVA_LANGUAGE_ID)

            Truth.assertThat(kotlinLang).isNotNull()
            Truth.assertThat(javaLang).isNotNull()
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun getPsiFile_virtualKotlinFile() {
        val tempFile = Files.createTempFile("Test", ".kt").toFile()
        val uastEnv = PsiEnvironmentUtils.createEnvironment(listOf(tempFile), emptyList())
        tempFile.delete() // Ensure file does not exist on disk

        val text =
            """
                package android.test
                class Test
            """
                .trimIndent()

        val psiFile = PsiEnvironmentUtils.getPsiFile(uastEnv, tempFile, text)

        Truth.assertThat(psiFile).isNotNull()
        Truth.assertThat((psiFile as org.jetbrains.kotlin.psi.KtFile).packageFqName.asString())
            .isEqualTo("android.test")
    }

    @Test
    fun getPsiFile_virtualJavaFile() {
        val tempFile = Files.createTempFile("Test", ".java").toFile()
        val uastEnv = PsiEnvironmentUtils.createEnvironment(listOf(tempFile), emptyList())
        tempFile.delete() // Ensure file does not exist on disk

        val text =
            """
                package android.test;
                class Test {}
            """
                .trimIndent()

        val psiFile = PsiEnvironmentUtils.getPsiFile(uastEnv, tempFile, text)

        Truth.assertThat(psiFile).isNotNull()
        Truth.assertThat((psiFile as com.intellij.psi.PsiJavaFile).packageName)
            .isEqualTo("android.test")
    }

    @Test
    fun getPsiFile_existingKotlinFile() {
        val tempFile = Files.createTempFile("Test", ".kt").toFile()
        try {
            val text =
                """
                    package android.test
                    class Test
                """
                    .trimIndent()
            tempFile.writeText(text)

            val uastEnv = PsiEnvironmentUtils.createEnvironment(listOf(tempFile), emptyList())

            val psiFile = PsiEnvironmentUtils.getPsiFile(uastEnv, tempFile, text)

            Truth.assertThat(psiFile).isNotNull()
            Truth.assertThat((psiFile as org.jetbrains.kotlin.psi.KtFile).packageFqName.asString())
                .isEqualTo("android.test")
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun getPsiFile_existingJavaFile() {
        val tempFile = Files.createTempFile("Test", ".java").toFile()
        try {
            val text =
                """
                    package android.test;
                    class Test {}
                """
                    .trimIndent()
            tempFile.writeText(text)

            val uastEnv = PsiEnvironmentUtils.createEnvironment(listOf(tempFile), emptyList())

            val psiFile = PsiEnvironmentUtils.getPsiFile(uastEnv, tempFile, text)

            Truth.assertThat(psiFile).isNotNull()
            Truth.assertThat((psiFile as com.intellij.psi.PsiJavaFile).packageName)
                .isEqualTo("android.test")
        } finally {
            tempFile.delete()
        }
    }
}
