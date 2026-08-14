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

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.platform.test.annotations.DisabledOnRavenwood
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.FileOutputStream
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@DisabledOnRavenwood(reason = "ImageView requires device graphics")
@SmallTest
@RunWith(AndroidJUnit4::class)
class NotificationRowImageViewTest : SysuiTestCase() {

    private lateinit var testFile: File
    private lateinit var testUri: Uri
    private lateinit var imageView: NotificationRowImageView

    @Before
    fun setUp() {
        testFile = File.createTempFile("test_image_", ".png", context.cacheDir)
        FileOutputStream(testFile).use { out ->
            val bitmap = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        testUri = Uri.fromFile(testFile)
        imageView = NotificationRowImageView(context)
    }

    @After
    fun tearDown() {
        if (testFile.exists()) {
            testFile.delete()
        }
    }

    @Test
    fun setImageIcon_withContentUri_decodesToHardwareBitmap() {
        val icon = Icon.createWithContentUri(testUri)

        imageView.setImageIcon(icon)

        val drawable = imageView.drawable
        assertThat(drawable).isInstanceOf(BitmapDrawable::class.java)
        val bitmap = (drawable as BitmapDrawable).bitmap
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.HARDWARE)
    }

    @Test
    fun setImageIconAsync_withContentUri_decodesToHardwareBitmap() {
        val icon = Icon.createWithContentUri(testUri)

        val runnable = imageView.setImageIconAsync(icon)
        assertThat(runnable).isNotNull()
        runnable!!.run()

        val drawable = imageView.drawable
        assertThat(drawable).isInstanceOf(BitmapDrawable::class.java)
        val bitmap = (drawable as BitmapDrawable).bitmap
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.HARDWARE)
    }

    @Test
    fun setImageIcon_withContentUriAndTint_decodesToHardwareBitmap() {
        val icon =
            Icon.createWithContentUri(testUri)
                .setTint(Color.RED)
                .setTintMode(PorterDuff.Mode.SRC_IN)

        imageView.setImageIcon(icon)

        val drawable = imageView.drawable
        assertThat(drawable).isInstanceOf(BitmapDrawable::class.java)
        val bitmap = (drawable as BitmapDrawable).bitmap
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.HARDWARE)
    }

    @Test
    fun setImageIcon_withAdaptiveContentUri_wrapsInAdaptiveIconDrawable() {
        val icon = Icon.createWithAdaptiveBitmapContentUri(testUri)

        imageView.setImageIcon(icon)

        val drawable = imageView.drawable
        assertThat(drawable).isInstanceOf(AdaptiveIconDrawable::class.java)
    }

    @Test
    fun setImageURI_withFileUri_decodesToHardwareBitmap() {
        imageView.setImageURI(testUri)

        val drawable = imageView.drawable
        assertThat(drawable).isInstanceOf(BitmapDrawable::class.java)
        val bitmap = (drawable as BitmapDrawable).bitmap
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.HARDWARE)
    }

    @Test
    fun setImageURIAsync_withFileUri_decodesToHardwareBitmap() {
        val runnable = imageView.setImageURIAsync(testUri)
        assertThat(runnable).isNotNull()
        runnable!!.run()

        val drawable = imageView.drawable
        assertThat(drawable).isInstanceOf(BitmapDrawable::class.java)
        val bitmap = (drawable as BitmapDrawable).bitmap
        assertThat(bitmap.config).isEqualTo(Bitmap.Config.HARDWARE)
    }

    @Test
    fun setImageURI_withResourceUri_fallsBackToSuper() {
        val resUri =
            Uri.parse(
                "${ContentResolver.SCHEME_ANDROID_RESOURCE}://android/${android.R.drawable.ic_menu_add}"
            )

        imageView.setImageURI(resUri)

        assertThat(imageView.drawable).isNotNull()
    }

    @Test
    fun setImageURIAsync_withResourceUri_fallsBackToSuper() {
        val resUri =
            Uri.parse(
                "${ContentResolver.SCHEME_ANDROID_RESOURCE}://android/${android.R.drawable.ic_menu_add}"
            )

        val runnable = imageView.setImageURIAsync(resUri)
        assertThat(runnable).isNotNull()
        runnable!!.run()

        assertThat(imageView.drawable).isNotNull()
    }

    @Test
    fun setImageIcon_withDirectBitmap_preservesSoftwareBitmap() {
        val softwareBitmap = Bitmap.createBitmap(50, 50, Bitmap.Config.ARGB_8888)
        val icon = Icon.createWithBitmap(softwareBitmap)

        imageView.setImageIcon(icon)

        val drawable = imageView.drawable
        assertThat(drawable).isInstanceOf(BitmapDrawable::class.java)
        val bitmap = (drawable as BitmapDrawable).bitmap
        assertThat(bitmap.config).isNotEqualTo(Bitmap.Config.HARDWARE)
    }
}
