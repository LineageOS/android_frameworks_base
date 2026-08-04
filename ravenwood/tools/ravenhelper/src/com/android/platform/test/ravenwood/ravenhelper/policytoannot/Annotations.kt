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

package com.android.platform.test.ravenwood.ravenhelper.policytoannot

import com.android.hoststubgen.filters.FilterPolicy


/**
 * This class knows about the Ravenwood annotations.
 */
class Annotations {
    enum class Target {
        Class,
        Field,
        Method,
    }

    companion object {
        const val RAVENWOOD_KEEP_PARTIAL_CLASS_NAME = "android.ravenwood.annotation.RavenwoodKeepPartialClass"
        const val RAVENWOOD_KEEP_WHOLE_CLASS_NAME = "android.ravenwood.annotation.RavenwoodKeepWholeClass"

        const val RAVENWOOD_KEEP_PARTIAL_CLASS = "@$RAVENWOOD_KEEP_PARTIAL_CLASS_NAME"
        const val RAVENWOOD_KEEP_WHOLE_CLASS = "@$RAVENWOOD_KEEP_WHOLE_CLASS_NAME"
        const val RAVENWOOD_KEEP = "@android.ravenwood.annotation.RavenwoodKeep"
        const val RAVENWOOD_REPLACE = "@android.ravenwood.annotation.RavenwoodReplace"
        const val RAVENWOOD_REDIRECT = "@android.ravenwood.annotation.RavenwoodRedirect"
        const val RAVENWOOD_THROW = "@android.ravenwood.annotation.RavenwoodThrow"
        const val RAVENWOOD_IGNORE = "@android.ravenwood.annotation.RavenwoodIgnore"
        const val RAVENWOOD_REMOVE = "@android.ravenwood.annotation.RavenwoodRemove"
        const val RAVENWOOD_KEEP_STATIC_INITIALIZER = "@android.ravenwood.annotation.RavenwoodKeepStaticInitializer"
        const val RAVENWOOD_CLASS_LOAD_HOOK = "android.ravenwood.annotation.RavenwoodClassLoadHook"
        const val RAVENWOOD_REDIRECTION_CLASS = "android.ravenwood.annotation.RavenwoodRedirectionClass"
    }

    fun get(policy: FilterPolicy, target: Target): String? {
        return when (policy) {
            FilterPolicy.Keep ->
                if (target == Target.Class) {
                    RAVENWOOD_KEEP_PARTIAL_CLASS
                } else {
                    RAVENWOOD_KEEP
                }
            FilterPolicy.KeepClass ->
                RAVENWOOD_KEEP_WHOLE_CLASS
            FilterPolicy.Substitute ->
                RAVENWOOD_REPLACE
            FilterPolicy.Redirect ->
                RAVENWOOD_REDIRECT
            FilterPolicy.Throw ->
                RAVENWOOD_THROW
            FilterPolicy.Ignore ->
                RAVENWOOD_IGNORE
            FilterPolicy.Remove ->
                RAVENWOOD_REMOVE
            // Can't convert to an annotation.
            FilterPolicy.AnnotationAllowed, FilterPolicy.Experimental,
            FilterPolicy.ExperimentalClass, FilterPolicy.IgnoreClass, FilterPolicy.ThrowClass
                 -> null
        }
    }

    /**
     * Keeping <clinit> requires a special policy on the class.
     */
    fun getClassInitializerPolicy(policy: FilterPolicy): String? {
        if (policy == FilterPolicy.Keep) {
            return RAVENWOOD_KEEP_STATIC_INITIALIZER
        }
        return null
    }

    private fun withArg(annot: String, arg: String): String {
        return "@$annot(\"$arg\")"
    }

    fun getClassLoadHookAnnotation(arg: String): String {
        return withArg(RAVENWOOD_CLASS_LOAD_HOOK, arg)
    }

    fun getRedirectionClassAnnotation(arg: String): String {
        return withArg(RAVENWOOD_REDIRECTION_CLASS, arg)
    }
}
