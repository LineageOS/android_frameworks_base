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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.row

import android.text.Spanned
import android.text.style.ImageSpan
import android.view.View
import android.widget.TextView

/**
 * An interface that can be implemented by a drawable to properly handle animating image spans.
 * Usually image spans aren't properly invalidated since they lack the callback to the TextView. As
 * a result, if they have internal animations, the hosting TextView doesn't get invalidated. This
 * integration fixes it.
 */
interface ImageSpanHandlingDrawable {
    fun addViewToInvalidate(view: View)

    fun removeViewFromInvalidate(view: View)

    companion object {
        @JvmStatic
        fun bindSpansForTextView(textView: TextView) {
            if (textView != null) {
                val text: CharSequence? = textView.getText()
                if (text is Spanned) {
                    val spanned = text
                    val spans =
                        spanned.getSpans<ImageSpan?>(0, spanned.length, ImageSpan::class.java)
                    for (span in spans) {
                        val drawable = span?.getDrawable()
                        if (drawable is ImageSpanHandlingDrawable) {
                            (drawable as ImageSpanHandlingDrawable).addViewToInvalidate(textView)
                        }
                    }
                }
            }
        }
    }
}
