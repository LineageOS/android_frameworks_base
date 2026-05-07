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

import com.android.tools.lint.UastEnvironment
import com.android.tools.lint.detector.api.Project
import com.android.tools.lint.detector.api.Severity
import com.intellij.openapi.vfs.StandardFileSystems
import com.intellij.pom.java.LanguageLevel
import com.intellij.psi.PsiManager
import java.io.File
import org.jetbrains.kotlin.config.ApiVersion
import org.jetbrains.kotlin.config.LanguageVersion
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl

object PsiEnvironmentUtils {
    const val KOTLIN_LANGUAGE_ID = "kotlin"
    const val JAVA_LANGUAGE_ID = "JAVA"

    fun createEnvironment(
        sourcePaths: List<File>,
        classpath: List<File>,
        jdkHome: File? = null,
    ): UastEnvironment {
        val config = UastEnvironment.Configuration.create()
        config.javaLanguageLevel = LanguageLevel.HIGHEST

        val languageLevel = LanguageVersion.LATEST_STABLE
        config.kotlinCompilerConfig.put(
            org.jetbrains.kotlin.config.CommonConfigurationKeys.LANGUAGE_VERSION_SETTINGS,
            LanguageVersionSettingsImpl(
                languageLevel,
                ApiVersion.createByLanguageVersion(languageLevel),
            ),
        )

        val rootDir = sourcePaths.firstOrNull()?.parentFile ?: File(".")

        val lintClient =
            object : com.android.tools.lint.LintCliClient("ProtoLogTool") {
                override fun log(
                    severity: Severity,
                    exception: Throwable?,
                    format: String?,
                    vararg args: Any,
                ) {}

                override fun readFile(file: File): CharSequence = file.readText()
            }

        val lintProject = Project.create(lintClient, rootDir, rootDir)
        lintProject.javaSourceFolders.addAll(sourcePaths)
        lintProject.javaLibraries.addAll(classpath)

        config.addModules(
            listOf(
                UastEnvironment.Module(
                    lintProject,
                    jdkHome,
                    includeTests = false,
                    includeTestFixtureSources = false,
                    isUnitTest = false,
                )
            )
        )

        val env = UastEnvironment.create(config)
        env.analyzeFiles(sourcePaths)
        return env
    }

    fun getPsiFile(env: UastEnvironment, file: File, text: String): com.intellij.psi.PsiFile? {
        val virtualFile = StandardFileSystems.local().findFileByPath(file.absolutePath)
        val psiManager = PsiManager.getInstance(env.ideaProject)
        val psiFile =
            if (virtualFile != null) {
                psiManager.findFile(virtualFile) ?: return null
            } else {
                val language =
                    if (file.extension == "kt") {
                        com.intellij.lang.Language.findLanguageByID(KOTLIN_LANGUAGE_ID)
                            ?: return null
                    } else {
                        com.intellij.lang.Language.findLanguageByID(JAVA_LANGUAGE_ID) ?: return null
                    }
                com.intellij.psi.PsiFileFactory.getInstance(env.ideaProject)
                    .createFileFromText(file.name, language, text) ?: return null
            }
        return psiFile
    }
}
