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

package com.android.systemui.notifications.stack.component.preview

internal object Fakes {
    private val ANDROID_RELEASES: List<String> =
        listOf(
            "Cupcake",
            "Donut",
            "Eclair",
            "Froyo",
            "Gingerbread",
            "Honeycomb",
            "Ice Cream Sandwich",
            "Jelly Bean",
            "KitKat",
            "Lollipop",
            "Marshmallow",
            "Nougat",
            "Oreo",
            "Pie",
            "Quince Tart",
            "Red Velvet Cake",
            "Snow Cone",
            "Tiramisu",
            "Upside Down Cake",
            "Vanilla Ice Cream",
            "Baklava",
            "Cinnamon Bun",
        )

    /** Build a fake item for the [i]th iteration in the list. */
    fun fakeItem(i: Int): DemoItem {
        val releaseName = ANDROID_RELEASES[i % ANDROID_RELEASES.size]
        return DemoItem(
            initial = releaseName.first(),
            title = releaseName,
            key = "${i / ANDROID_RELEASES.size}-[$releaseName]",
        )
    }

    /** Build [n] number of fake items. */
    fun fakeItems(n: Int): List<DemoItem> = List(n, ::fakeItem)
}
