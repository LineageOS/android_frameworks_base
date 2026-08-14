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

package com.android.systemui.statusbar.notification.row

import android.platform.test.annotations.DisabledOnRavenwood
import android.util.AttributeSet
import android.util.Xml
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.xmlpull.v1.XmlPullParser

@DisabledOnRavenwood(reason = "ImageView requires device graphics")
@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationImageViewFactoryTest : SysuiTestCase() {

    private lateinit var factory: NotificationImageViewFactory
    private lateinit var attrs: AttributeSet
    private val row: ExpandableNotificationRow = mock()

    @Before
    fun setUp() {
        factory = NotificationImageViewFactory()
        val parser = context.resources.getLayout(android.R.layout.activity_list_item)
        var type: Int
        while (
            parser.next().also { type = it } != XmlPullParser.START_TAG &&
                type != XmlPullParser.END_DOCUMENT
        ) {
            // Seek to first start tag
        }
        attrs = Xml.asAttributeSet(parser)
    }

    @Test
    fun instantiate_imageViewName_returnsNotificationRowImageView() {
        val view =
            factory.instantiate(
                row = row,
                layoutType = NotificationRowContentBinder.FLAG_CONTENT_VIEW_EXPANDED,
                parent = null,
                name = "ImageView",
                context = context,
                attrs = attrs,
            )

        assertThat(view).isInstanceOf(NotificationRowImageView::class.java)
    }

    @Test
    fun instantiate_fullyQualifiedImageViewName_returnsNotificationRowImageView() {
        val view =
            factory.instantiate(
                row = row,
                layoutType = NotificationRowContentBinder.FLAG_CONTENT_VIEW_EXPANDED,
                parent = null,
                name = "android.widget.ImageView",
                context = context,
                attrs = attrs,
            )

        assertThat(view).isInstanceOf(NotificationRowImageView::class.java)
    }

    @Test
    fun instantiate_otherViewName_returnsNull() {
        val view =
            factory.instantiate(
                row = row,
                layoutType = NotificationRowContentBinder.FLAG_CONTENT_VIEW_EXPANDED,
                parent = null,
                name = "TextView",
                context = context,
                attrs = attrs,
            )

        assertThat(view).isNull()
    }
}
