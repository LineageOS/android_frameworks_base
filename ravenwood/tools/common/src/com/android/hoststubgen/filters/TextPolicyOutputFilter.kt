/*
 * Copyright (C) 2023 The Android Open Source Project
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

import com.android.hoststubgen.addNonNullElement
import com.android.hoststubgen.asm.ClassNodes
import com.android.hoststubgen.asm.getDirectOuterClass
import com.android.hoststubgen.asm.toHumanReadableClassName

// TODO: Validate all input names.

/**
 * Filter that keeps policies parsed from policy files in memory.
 */
class TextPolicyOutputFilter(
    private val classes: ClassNodes,
    fallback: OutputFilter,
    private val policies: Map<String, FilterPolicyWithReason> = emptyMap(),
    private val renames: Map<String, String> = emptyMap(),
    private val redirectionClasses: Map<String, String> = emptyMap(),
    private val classLoadHooks: Map<String, String> = emptyMap(),
    private val methodCallReplaceSpecs: List<MethodCallReplaceSpec> = emptyList(),
    private val typeRenameSpecs: List<TypeRenameSpec> = emptyList(),
    private val methodEnterExitLogs: Set<String> = emptySet(),
) : DelegatingFilter(fallback) {

    private fun getClassKey(className: String): String {
        return className.toHumanReadableClassName()
    }

    private fun getFieldKey(className: String, fieldName: String): String {
        return getClassKey(className) + "." + fieldName
    }

    private fun getMethodKey(className: String, methodName: String, signature: String): String {
        return getClassKey(className) + "." + methodName + ";" + signature
    }

    override fun getPolicyForClass(className: String): FilterPolicyWithReason {
        val policy = policies[getClassKey(className)]

        return resolveTextPolicyForClass(policy) { super.getPolicyForClass(className) }
    }

    override fun getPolicyForField(className: String, fieldName: String): FilterPolicyWithReason {
        // Fields do not have experimental policy, so no need for complicated logic
        return policies[getFieldKey(className, fieldName)]
            ?: super.getPolicyForField(className, fieldName)
    }

    override fun getPolicyForMethod(
        className: String,
        methodName: String,
        descriptor: String,
    ): FilterPolicyWithReason {
        val policy = policies[getMethodKey(className, methodName, descriptor)]
            ?: policies[getMethodKey(className, methodName, "*")]

        return resolveTextPolicyForMethod(policy) {
            super.getPolicyForMethod(className, methodName, descriptor)
        }
    }

    override fun getRenameTo(className: String, methodName: String, descriptor: String): String? {
        return renames[getMethodKey(className, methodName, descriptor)]
            ?: renames[getMethodKey(className, methodName, "*")]
            ?: super.getRenameTo(className, methodName, descriptor)
    }

    override fun getRedirectionClass(className: String): String? {
        return redirectionClasses[getClassKey(className)]
            ?: super.getRedirectionClass(className)
    }

    override fun getClassLoadHooks(className: String): List<String> {
        return addNonNullElement(
            super.getClassLoadHooks(className),
            classLoadHooks[getClassKey(className)]
        )
    }

    override fun hasAnyMethodCallReplace(): Boolean {
        return methodCallReplaceSpecs.isNotEmpty() || super.hasAnyMethodCallReplace()
    }

    override fun getMethodCallReplaceTo(
        className: String,
        methodName: String,
        descriptor: String,
    ): MethodReplaceTarget? {
        // Maybe use 'Tri' if we end up having too many replacements.
        methodCallReplaceSpecs.forEach {
            if (className == it.fromClass &&
                methodName == it.fromMethod
            ) {
                if (it.fromDescriptor == "*" || descriptor == it.fromDescriptor) {
                    return MethodReplaceTarget(it.toClass, it.toMethod)
                }
            }
        }
        return super.getMethodCallReplaceTo(className, methodName, descriptor)
    }

    override fun remapType(className: String): String? {
        typeRenameSpecs.forEach {
            if (it.typeInternalNamePattern.matcher(className).matches()) {
                return it.typeInternalNamePrefix + className
            }
        }
        return super.remapType(className)
    }

    override fun shouldMethodCallEnterExitLog(
        className: String,
        methodName: String,
        descriptor: String,
    ): Boolean {
        // 1. Check per-method policy first
        if (methodEnterExitLogs.contains(getMethodKey(className, methodName, descriptor)) ||
            methodEnterExitLogs.contains(getMethodKey(className, methodName, "*"))
        ) {
            return true
        }

        // 2. Check class-wide policy (recursively for outer classes)
        var currentClass: String? = getClassKey(className)
        while (currentClass != null) {
            if (methodEnterExitLogs.contains(currentClass)) {
                return true
            }
            currentClass = classes.getDirectOuterClass(currentClass)
        }

        // 3. Fallback
        return super.shouldMethodCallEnterExitLog(className, methodName, descriptor)
    }
}
