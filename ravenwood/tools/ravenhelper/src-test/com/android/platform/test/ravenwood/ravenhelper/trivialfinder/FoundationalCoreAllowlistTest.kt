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
 * Unit tests for FoundationalCoreAllowlist.
 *
 * Verifies standard Java/Kotlin detection and validation of curated Tier 1 allowlist
 * classes (Parcel, Collections, Utils, Rect, Uri, ComponentName).
 */
package com.android.platform.test.ravenwood.ravenhelper.trivialfinder

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FoundationalCoreAllowlistTest {

    @Test
    fun testStandardJavaOrKotlin() {
        assertThat(FoundationalCoreAllowlist.isStandardJavaOrKotlin("java/lang/String")).isTrue()
        assertThat(FoundationalCoreAllowlist.isStandardJavaOrKotlin("java.util.List")).isTrue()
        assertThat(FoundationalCoreAllowlist.isStandardJavaOrKotlin("javax/crypto/Cipher")).isTrue()
        assertThat(FoundationalCoreAllowlist.isStandardJavaOrKotlin("kotlin/Pair")).isTrue()
        assertThat(FoundationalCoreAllowlist.isStandardJavaOrKotlin("kotlinx/coroutines/Job")).isTrue()

        assertThat(FoundationalCoreAllowlist.isStandardJavaOrKotlin("android/os/Bundle")).isFalse()
        assertThat(FoundationalCoreAllowlist.isStandardJavaOrKotlin("android/app/Activity")).isFalse()
    }

    @Test
    fun testFoundationalCoreAllowlistClasses() {
        // Category 1: Parcel & Bundles
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/os/Parcelable")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/os/Parcelable\$Creator")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/os/Parcel")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/os/Bundle")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/os/PersistableBundle")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/os/BaseBundle")).isTrue()

        // Category 2: Collections & Data Structures
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/ArraySet")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/ArrayMap")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/SparseArray")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/LruCache")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/Pair")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/Range")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/Size")).isTrue()

        // Category 3: Utilities, Text & Math
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/MathUtils")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/Log")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/util/Patterns")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/text/TextUtils")).isTrue()

        // Category 4: Geometry
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/graphics/Point")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/graphics/Rect")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/graphics/Insets")).isTrue()

        // Category 5: Uri & ComponentName
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/net/Uri")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/net/Uri\$Builder")).isTrue()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/content/ComponentName")).isTrue()
    }

    @Test
    fun testNonFoundationalClassesRejected() {
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/app/Activity")).isFalse()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/os/ServiceManager")).isFalse()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/view/View")).isFalse()
        assertThat(FoundationalCoreAllowlist.isFoundationalCore("android/hardware/Camera")).isFalse()
    }
}
