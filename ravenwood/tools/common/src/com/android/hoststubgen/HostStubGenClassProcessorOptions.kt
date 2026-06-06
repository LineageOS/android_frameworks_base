/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.hoststubgen

import com.android.hoststubgen.filters.FilterPolicy
import com.android.hoststubgen.utils.ArgIterator
import com.android.hoststubgen.utils.BaseOptions
import com.android.hoststubgen.utils.ClassDescriptorSet
import com.android.hoststubgen.utils.FileOrResource
import com.android.hoststubgen.utils.SetOnce
import com.android.hoststubgen.utils.ensureDirExists
import com.android.hoststubgen.utils.ensureFileExists

private fun parsePackageRedirect(fromColonTo: String): Pair<String, String> {
    val colon = fromColonTo.indexOf(':')
    if ((colon < 1) || (colon + 1 >= fromColonTo.length)) {
        throw ArgumentsException("--package-redirect must be a colon-separated string")
    }
    // TODO check for duplicates
    return Pair(fromColonTo.substring(0, colon), fromColonTo.substring(colon + 1))
}

/**
 * Options to configure [HostStubGenClassProcessor].
 */
open class HostStubGenClassProcessorOptions(
    /** Input jar files, or directories containing *.class files */
    val inJars: MutableList<String> = mutableListOf(),

    val keepAnnotations: MutableSet<String> = mutableSetOf(),
    val throwAnnotations: MutableSet<String> = mutableSetOf(),
    val removeAnnotations: MutableSet<String> = mutableSetOf(),
    val ignoreAnnotations: MutableSet<String> = mutableSetOf(),
    val throwButSupportedAnnotations: MutableSet<String> = mutableSetOf(),
    val keepClassAnnotations: MutableSet<String> = mutableSetOf(),
    val partiallyAllowedAnnotations: MutableSet<String> = mutableSetOf(),
    val redirectAnnotations: MutableSet<String> = mutableSetOf(),

    val substituteAnnotations: MutableSet<String> = mutableSetOf(),
    val redirectionClassAnnotations: MutableSet<String> = mutableSetOf(),
    val classLoadHookAnnotations: MutableSet<String> = mutableSetOf(),
    val keepStaticInitializerAnnotations: MutableSet<String> = mutableSetOf(),

    val packageRedirects: MutableList<Pair<String, String>> = mutableListOf(),

    val annotationAllowedClassesFile: SetOnce<String?> = SetOnce(null),

    val defaultClassLoadHook: SetOnce<String?> = SetOnce(null),
    val defaultMethodCallHook: SetOnce<String?> = SetOnce(null),
    val experimentalMethodCallHook: SetOnce<String?> = SetOnce(null),
    val methodEnterHook: SetOnce<String?> = SetOnce(null),
    val methodExitHook: SetOnce<String?> = SetOnce(null),

    val policyOverrideFiles: MutableList<FileOrResource> = mutableListOf(),

    val defaultPolicy: SetOnce<FilterPolicy> = SetOnce(FilterPolicy.Remove),

    val deleteFinals: SetOnce<Boolean> = SetOnce(false),

    val throwExceptionType: SetOnce<String> = SetOnce("java.lang.UnsupportedOperationException"),

    val disableJdkPatch: SetOnce<Boolean> = SetOnce(false),

    val ensureOutermostClassAnnotation: SetOnce<Boolean> = SetOnce(true),

    val enableClassChecker: SetOnce<Boolean> = SetOnce(false),
    val enablePreTrace: SetOnce<Boolean> = SetOnce(false),
    val enablePostTrace: SetOnce<Boolean> = SetOnce(false),

    val substituteSuffix: SetOnce<String> = SetOnce("\$ravenwood"),

    val allAnnotationSet: ClassDescriptorSet = ClassDescriptorSet()
) : BaseOptions() {

    private val allAnnotations = mutableSetOf<String>()

    private fun ensureUniqueAnnotation(name: String): String {
        if (!allAnnotations.add(name)) {
            throw DuplicateAnnotationException(name)
        }
        return name
    }

    override fun parseOption(option: String, args: ArgIterator): Boolean {
        // Define some shorthands...
        fun nextArg(): String = args.nextArgRequired(option)
        fun MutableSet<String>.addUniqueAnnotationArg(): String =
            nextArg().also {
                this += ensureUniqueAnnotation(it)
                allAnnotationSet.addType(it)
            }

        when (option) {
            "--in-jar" -> inJars.add(nextArg().ensureFileExists())

            "--in-dir" -> inJars.add(nextArg().ensureDirExists())

            "--policy-override-file" -> policyOverrideFiles.add(FileOrResource(nextArg()))

            "--default-remove" -> defaultPolicy.set(FilterPolicy.Remove)
            "--default-throw" -> defaultPolicy.set(FilterPolicy.ThrowClass)
            "--default-keep" -> defaultPolicy.set(FilterPolicy.KeepClass)
            "--default-exp" -> defaultPolicy.set(FilterPolicy.ExperimentalClass)

            "--keep-annotation" ->
                keepAnnotations.addUniqueAnnotationArg()

            "--keep-class-annotation" ->
                keepClassAnnotations.addUniqueAnnotationArg()

            "--partially-allowed-annotation" ->
                partiallyAllowedAnnotations.addUniqueAnnotationArg()

            "--throw-annotation" ->
                throwAnnotations.addUniqueAnnotationArg()

            "--throw-but-supported-annotation" ->
                throwButSupportedAnnotations.addUniqueAnnotationArg()

            "--remove-annotation" ->
                removeAnnotations.addUniqueAnnotationArg()

            "--ignore-annotation" ->
                ignoreAnnotations.addUniqueAnnotationArg()

            "--substitute-annotation" ->
                substituteAnnotations.addUniqueAnnotationArg()

            "--redirect-annotation" ->
                redirectAnnotations.addUniqueAnnotationArg()

            "--redirection-class-annotation" ->
                redirectionClassAnnotations.addUniqueAnnotationArg()

            "--class-load-hook-annotation" ->
                classLoadHookAnnotations.addUniqueAnnotationArg()

            "--keep-static-initializer-annotation" ->
                keepStaticInitializerAnnotations.addUniqueAnnotationArg()

            "--package-redirect" ->
                packageRedirects += parsePackageRedirect(nextArg())

            "--annotation-allowed-classes-file" ->
                annotationAllowedClassesFile.set(nextArg())

            "--default-class-load-hook" ->
                defaultClassLoadHook.set(nextArg())

            "--default-method-call-hook" ->
                defaultMethodCallHook.set(nextArg())

            "--experimental-method-call-hook" ->
                experimentalMethodCallHook.set(nextArg())

            "--method-enter-hook" ->
                methodEnterHook.set(nextArg())

            "--method-exit-hook" ->
                methodExitHook.set(nextArg())

            "--delete-finals" -> deleteFinals.set(true)

            "--throw-exception" -> throwExceptionType.set(nextArg())

            "--replace-suffix" -> substituteSuffix.set(nextArg())

            "--no-jdk-patch" -> disableJdkPatch.set(true)

            "--ensure-outermost-class-annotation" -> ensureOutermostClassAnnotation.set(true)
            "--no-ensure-outermost-class-annotation" -> ensureOutermostClassAnnotation.set(false)

            // Following options are for debugging.
            "--enable-class-checker" -> enableClassChecker.set(true)
            "--no-class-checker" -> enableClassChecker.set(false)

            "--enable-pre-trace" -> enablePreTrace.set(true)
            "--no-pre-trace" -> enablePreTrace.set(false)

            "--enable-post-trace" -> enablePostTrace.set(true)
            "--no-post-trace" -> enablePostTrace.set(false)

            else -> return false
        }

        return true
    }

    override fun checkArgs() {
        super.checkArgs()
        if (inJars.isEmpty()) {
            throw ArgumentsException("Required option missing: --in-jar")
        }
        if ((methodEnterHook.get != null) != (methodExitHook.get != null)) {
            throw ArgumentsException("Either both --method-enter-hook and --method-exit-hook must be set, or neither.")
        }
    }

    override fun dumpFields(): String {
        return """
            keepAnnotations=$keepAnnotations,
            throwAnnotations=$throwAnnotations,
            removeAnnotations=$removeAnnotations,
            ignoreAnnotations=$ignoreAnnotations,
            throwButSupportedAnnotations=$throwButSupportedAnnotations,
            keepClassAnnotations=$keepClassAnnotations,
            partiallyAllowedAnnotations=$partiallyAllowedAnnotations,
            substituteAnnotations=$substituteAnnotations,
            nativeSubstituteAnnotations=$redirectionClassAnnotations,
            classLoadHookAnnotations=$classLoadHookAnnotations,
            keepStaticInitializerAnnotations=$keepStaticInitializerAnnotations,
            packageRedirects=$packageRedirects,
            annotationAllowedClassesFile=$annotationAllowedClassesFile,
            defaultClassLoadHook=$defaultClassLoadHook,
            defaultMethodCallHook=$defaultMethodCallHook,
            experimentalMethodCallHook=$experimentalMethodCallHook,
            methodEnterHook=$methodEnterHook,
            methodExitHook=$methodExitHook,
            policyOverrideFiles=${policyOverrideFiles.toTypedArray().contentToString()},
            defaultPolicy=$defaultPolicy,
            deleteFinals=$deleteFinals,
            throwExceptionType=$throwExceptionType,
            disableJdkPatch=$disableJdkPatch,
            ensureOutermostClassAnnotation=$ensureOutermostClassAnnotation,
            enableClassChecker=$enableClassChecker,
            enablePreTrace=$enablePreTrace,
            enablePostTrace=$enablePostTrace,
            inJars=$inJars,
        """.trimIndent()
    }
}
