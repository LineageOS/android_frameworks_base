/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext

import android.content.Context
import android.service.personalcontext.RenderToken
import android.service.personalcontext.insight.ActionableInsight
import android.service.personalcontext.insight.DisplayInsight
import android.service.personalcontext.insight.InsightFilter
import android.service.personalcontext.insight.PublishedContextInsight
import android.service.personalcontext.renderer.InsightRendererService
import android.widget.Toast
import javax.inject.Inject

class HaloRendererService @Inject constructor(private val context: Context) :
    InsightRendererService() {
    override fun onInitializeFilter(): InsightFilter {
        return InsightFilter.Builder()
            .addInsightType(DisplayInsight::class.java)
            .addInsightType(ActionableInsight::class.java)
            .build()
    }

    override fun onRender(
        publishedContextInsight: PublishedContextInsight,
        renderToken: RenderToken,
    ) {
        val details =
            (publishedContextInsight.insight as? DisplayInsight)?.details
                ?: (publishedContextInsight.insight as? ActionableInsight)?.displayDetails
        details?.let { Toast.makeText(context, it.title, Toast.LENGTH_LONG).show() }
    }
}
