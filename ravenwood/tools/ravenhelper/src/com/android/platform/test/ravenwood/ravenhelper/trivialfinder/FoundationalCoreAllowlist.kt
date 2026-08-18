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
 * Curated allowlist of foundational Android core classes used for Tier 1 classification.
 *
 * Defines the rock-solid, side-effect-free baseline classes (Parcel, Collections,
 * Utilities, Geometry, Uri, ComponentName) that Tier 1 candidate classes may depend on.
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

object FoundationalCoreAllowlist {

    private val ALLOWED_EXACT_CLASSES_INTERNAL: Set<String> = setOf(
        // Category 1: Parcel & Bundles (Data Transfer / Serialization)
        "android/os/Parcelable",
        "android/os/Parcelable\$Creator",
        "android/os/Parcelable\$ClassLoaderCreator",
        "android/os/Parcel",
        "android/os/Bundle",
        "android/os/PersistableBundle",
        "android/os/BaseBundle",
        "android/os/BadParcelableException",
        "android/os/ParcelUuid",
        "android/os/PatternMatcher",

        // Category 2: Collections & Data Structures (android.util.*)
        "android/util/ArraySet",
        "android/util/ArrayMap",
        "android/util/SparseArray",
        "android/util/SparseIntArray",
        "android/util/SparseLongArray",
        "android/util/SparseBooleanArray",
        "android/util/LongSparseArray",
        "android/util/LruCache",
        "android/util/Pair",
        "android/util/Range",
        "android/util/Size",
        "android/util/SizeF",
        "android/util/Rational",
        "android/util/Pools",
        "android/util/Pools\$Pool",
        "android/util/Pools\$SimplePool",
        "android/util/Pools\$SynchronizedPool",
        "android/util/CircularArray",
        "android/util/CircularIntArray",
        "android/util/AtomicFile",
        "android/util/FastImmutableArraySet",

        // Category 3: Core Utilities & Text / Math (android.util.*, android.text.*)
        "android/util/MathUtils",
        "android/util/Log",
        "android/util/Patterns",
        "android/util/Base64",
        "android/util/TimeUtils",
        "android/util/TypedValue",
        "android/util/CharsetUtils",
        "android/text/TextUtils",
        "android/text/TextUtils\$SimpleStringSplitter",
        "android/text/TextUtils\$StringSplitter",
        "android/text/TextUtils\$TruncateAt",

        // Category 4: Geometry & Coordinate Value Types (android.graphics.*)
        "android/graphics/Point",
        "android/graphics/PointF",
        "android/graphics/Rect",
        "android/graphics/RectF",
        "android/graphics/Insets",

        // Category 5: Identifiers & Routing Tokens (android.net.*, android.content.*)
        "android/net/Uri",
        "android/net/Uri\$Builder",
        "android/net/Uri\$StringUri",
        "android/net/Uri\$HierarchicalUri",
        "android/net/Uri\$OpaqueUri",
        "android/net/Uri\$Part",
        "android/net/Uri\$PathPart",
        "android/net/Uri\$AbstractPart",
        "android/net/Uri\$PathSegments",
        "android/net/Uri\$PathSegmentsBuilder",
        "android/content/ComponentName",
    )

    private val ALLOWED_CLASS_PREFIXES: List<String> = listOf(
        "android/net/Uri$",
        "android/os/Parcelable$",
        "android/util/Pools$",
        "android/text/TextUtils$",
    )

    /**
     * Checks if a class is part of the standard Java / Kotlin runtime (Tier 0).
     */
    fun isStandardJavaOrKotlin(internalName: String): Boolean {
        val name = internalName.replace('.', '/')
        return name.startsWith("java/") ||
                name.startsWith("javax/") ||
                name.startsWith("kotlin/") ||
                name.startsWith("kotlinx/")
    }

    /**
     * Checks if a class is in the Curated Foundational Android Core allowlist (Tier 1).
     */
    fun isFoundationalCore(internalName: String): Boolean {
        val name = internalName.replace('.', '/')
        if (isStandardJavaOrKotlin(name)) {
            return true
        }
        if (name in ALLOWED_EXACT_CLASSES_INTERNAL) {
            return true
        }
        return ALLOWED_CLASS_PREFIXES.any { name.startsWith(it) }
    }
}
