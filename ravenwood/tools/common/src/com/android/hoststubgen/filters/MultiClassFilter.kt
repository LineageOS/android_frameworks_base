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

import com.android.hoststubgen.asm.ClassNodes
import com.android.hoststubgen.asm.toHumanReadableClassName

/**
 * Interface that evaluates whether a class belongs to a multi-class group and returns its policy.
 */
interface MultiClassFilter {
    fun getPolicy(className: String): FilterPolicyWithReason?

    fun shouldCallEnterExitLog(className: String): Boolean = false
}

/**
 * Filter matching AIDL classes (top-level AIDL interface with $Stub and $Stub$Proxy).
 */
class AidlClassFilter(
    private val classes: ClassNodes,
    private val policy: FilterPolicyWithReason? = null,
    private val log: Boolean = false,
) : MultiClassFilter {
    override fun getPolicy(className: String): FilterPolicyWithReason? {
        return if (policy != null && isAidlClass(className)) policy else null
    }

    override fun shouldCallEnterExitLog(className: String): Boolean {
        return log && isAidlClass(className)
    }

    private fun isAidlClass(className: String): Boolean {
        return classes.hasClass(className) &&
                classes.hasClass("$className\$Stub") &&
                classes.hasClass("$className\$Stub\$Proxy")
    }
}

/**
 * Filter matching Feature Flags generated classes (*Flags, *FeatureFlags, etc.).
 */
class FeatureFlagsClassFilter(
    private val policy: FilterPolicyWithReason? = null,
    private val log: Boolean = false,
) : MultiClassFilter {
    override fun getPolicy(className: String): FilterPolicyWithReason? {
        return if (policy != null && isFeatureFlagsClass(className)) policy else null
    }

    override fun shouldCallEnterExitLog(className: String): Boolean {
        return log && isFeatureFlagsClass(className)
    }

    private fun isFeatureFlagsClass(className: String): Boolean {
        return className.endsWith("/Flags")
                || className.endsWith("/FeatureFlags")
                || className.endsWith("/FeatureFlagsImpl")
                || className.endsWith("/CustomFeatureFlags")
                || className.endsWith("/FakeFeatureFlagsImpl")
    }
}

/**
 * Filter matching Sysprops generated classes (android/sysprop/...Properties).
 */
class SyspropsClassFilter(
    private val policy: FilterPolicyWithReason? = null,
    private val log: Boolean = false,
) : MultiClassFilter {
    override fun getPolicy(className: String): FilterPolicyWithReason? {
        return if (policy != null && isSyspropsClass(className)) policy else null
    }

    override fun shouldCallEnterExitLog(className: String): Boolean {
        return log && isSyspropsClass(className)
    }

    private fun isSyspropsClass(className: String): Boolean {
        return className.startsWith("android/sysprop/") && className.endsWith("Properties")
    }
}

/**
 * Filter matching R resource classes (*.R or *.R$*).
 */
class RFileClassFilter(
    private val policy: FilterPolicyWithReason? = null,
    private val log: Boolean = false,
) : MultiClassFilter {
    override fun getPolicy(className: String): FilterPolicyWithReason? {
        return if (policy != null && isRClass(className)) policy else null
    }

    override fun shouldCallEnterExitLog(className: String): Boolean {
        return log && isRClass(className)
    }

    private fun isRClass(className: String): Boolean {
        return className.endsWith("/R") || className.contains("/R$")
    }
}

/**
 * Filter matching package policies using a [PackageTrie] internally for prefix matching.
 */
class PackageClassFilter(
    private val packagePolicies: PackageTrie<FilterPolicyWithReason>,
    private val packageLogPolicies: PackageTrie<Boolean> = PackageTrie(),
) : MultiClassFilter {
    override fun getPolicy(className: String): FilterPolicyWithReason? {
        return packagePolicies[className.toHumanReadableClassName()]
    }

    override fun shouldCallEnterExitLog(className: String): Boolean {
        return packageLogPolicies[className.toHumanReadableClassName()] == true
    }
}

/**
 * Filter matching classes extending or implementing specific superclasses or interfaces.
 */
class SubclassFilter(
    private val classes: ClassNodes,
    private val subclassPolicies: Map<String, FilterPolicyWithReason> = emptyMap(),
    private val subclassLogPolicies: Set<String> = emptySet(),
) : MultiClassFilter {
    override fun getPolicy(className: String): FilterPolicyWithReason? {
        return findPolicyForSubclass(className)
    }

    override fun shouldCallEnterExitLog(className: String): Boolean {
        return isSubclassLog(className)
    }

    private fun findPolicyForSubclass(className: String): FilterPolicyWithReason? {
        val cn = classes.findClass(className) ?: return null
        if (cn.superName == null) return null

        subclassPolicies[cn.superName]?.let { return it }
        cn.interfaces?.forEach { iface ->
            subclassPolicies[iface]?.let { return it }
        }

        cn.superName?.let { superName ->
            findPolicyForSubclass(superName)?.let { return it }
        }
        cn.interfaces?.forEach { iface ->
            findPolicyForSubclass(iface)?.let { return it }
        }
        return null
    }

    private fun isSubclassLog(className: String): Boolean {
        if (subclassLogPolicies.isEmpty()) return false
        val cn = classes.findClass(className) ?: return false
        if (cn.superName == null) return false

        if (subclassLogPolicies.contains(cn.superName)) return true
        cn.interfaces?.forEach { iface ->
            if (subclassLogPolicies.contains(iface)) return true
        }

        cn.superName?.let { superName ->
            if (isSubclassLog(superName)) return true
        }
        cn.interfaces?.forEach { iface ->
            if (isSubclassLog(iface)) return true
        }
        return false
    }
}

/**
 * Filter that applies policies to multiple classes based on an ordered list
 * of [MultiClassFilter] instances.
 */
class MultiClassTextPolicyFilter(
    fallback: OutputFilter,
    private val filters: List<MultiClassFilter>,
) : DelegatingFilter(fallback) {

    override fun getPolicyForClass(className: String): FilterPolicyWithReason {
        for (filter in filters) {
            val policy = filter.getPolicy(className)
            if (policy != null) {
                return resolveTextPolicyForClass(policy) { super.getPolicyForClass(className) }
            }
        }
        return resolveTextPolicyForClass(null) { super.getPolicyForClass(className) }
    }

    override fun shouldMethodCallEnterExitLog(
        className: String,
        methodName: String,
        descriptor: String,
    ): Boolean {
        return filters.any { it.shouldCallEnterExitLog(className) }
                || super.shouldMethodCallEnterExitLog(className, methodName, descriptor)
    }
}
