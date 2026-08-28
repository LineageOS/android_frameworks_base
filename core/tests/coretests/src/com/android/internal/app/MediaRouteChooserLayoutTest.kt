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

package com.android.internal.app

import android.content.Context
import android.platform.test.annotations.DisabledOnRavenwood
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry.getInstrumentation
import com.android.internal.R
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@DisabledOnRavenwood(reason = "LayoutInflater is not supported on Ravenwood")
@SmallTest
@RunWith(AndroidJUnit4::class)
class MediaRouteChooserLayoutTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = getInstrumentation().context
    }

    @Test
    fun onMeasure_ampleSpace_setsWrapContent() {
        val layoutInflater = LayoutInflater.from(context)
        val layout =
            layoutInflater.inflate(R.layout.media_route_chooser_dialog_with_consent, null)
                as MediaRouteChooserLayout

        // Measure with ample vertical space (e.g. 1000px height)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)

        layout.measure(widthSpec, heightSpec)

        val bottomScrollView = layout.findViewById<View>(R.id.media_route_bottom_scroll)
        assertThat(bottomScrollView).isNotNull()
        assertThat(bottomScrollView.layoutParams.height)
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    @Test
    fun onMeasure_constrainedSpace_splitsSpaceEqually() {
        val layoutInflater = LayoutInflater.from(context)
        val layout =
            layoutInflater.inflate(R.layout.media_route_chooser_dialog_with_consent, null)
                as MediaRouteChooserLayout

        // Measure with very constrained vertical space (e.g. 150px height)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(150, View.MeasureSpec.EXACTLY)

        layout.measure(widthSpec, heightSpec)

        val bottomScrollView = layout.findViewById<View>(R.id.media_route_bottom_scroll)
        assertThat(bottomScrollView).isNotNull()
        assertThat(bottomScrollView.layoutParams.height).isEqualTo(75)
    }

    @Test
    fun onMeasure_withPopulatedListView_ampleSpace_allocatesFullRemainingSpaceToList() {
        val layoutInflater = LayoutInflater.from(context)
        val layout =
            layoutInflater.inflate(R.layout.media_route_chooser_dialog_with_consent, null)
                as MediaRouteChooserLayout

        val listView = layout.findViewById<android.widget.ListView>(R.id.media_route_list)
        val dummyItems = (1..10).map { "Cast Device $it" }
        listView.adapter =
            android.widget.ArrayAdapter(context, android.R.layout.simple_list_item_1, dummyItems)

        // Measure with ample vertical space (e.g. 1000px height)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)

        layout.measure(widthSpec, heightSpec)

        val bottomScrollView = layout.findViewById<View>(R.id.media_route_bottom_scroll)
        val listContainer = layout.findViewById<View>(R.id.media_route_list_container)

        assertThat(bottomScrollView.layoutParams.height)
            .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT)
        assertThat(bottomScrollView.measuredHeight).isGreaterThan(0)
        assertThat(listContainer.measuredHeight).isGreaterThan(0)
        assertThat(layout.measuredHeight).isEqualTo(1000)
    }

    @Test
    fun onMeasure_withPopulatedListView_constrainedSpace_splitsSpaceEqually() {
        val layoutInflater = LayoutInflater.from(context)
        val layout =
            layoutInflater.inflate(R.layout.media_route_chooser_dialog_with_consent, null)
                as MediaRouteChooserLayout

        val listView = layout.findViewById<android.widget.ListView>(R.id.media_route_list)
        val dummyItems = (1..10).map { "Cast Device $it" }
        listView.adapter =
            android.widget.ArrayAdapter(context, android.R.layout.simple_list_item_1, dummyItems)

        // Measure with constrained space (e.g. 200px height)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)

        layout.measure(widthSpec, heightSpec)

        val bottomScrollView = layout.findViewById<View>(R.id.media_route_bottom_scroll)
        val listContainer = layout.findViewById<View>(R.id.media_route_list_container)

        // Bottom scroll view gets half the available height (100px)
        assertThat(bottomScrollView.layoutParams.height).isEqualTo(100)
        assertThat(bottomScrollView.measuredHeight).isEqualTo(100)
        assertThat(listContainer.measuredHeight).isGreaterThan(0)
        assertThat(layout.measuredHeight).isEqualTo(200)
    }
}
