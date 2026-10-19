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

package com.android.internal.widget;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.InsetDrawable;
import android.net.Uri;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.frameworks.coretests.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@Presubmit
public class BigPictureNotificationImageViewTest {

    private Context mContext;
    private BigPictureNotificationImageView mView;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        mView = new BigPictureNotificationImageView(mContext);
    }

    @Test
    public void largeResourceIcon_setImageIcon_resizesImage() {
        mView.setImageIcon(Icon.createWithResource(mContext, R.drawable.big_a));
        assertResizedBitmap(mView.getDrawable());
    }

    @Test
    public void largeResourceIcon_setImageIconAsync_resizesImage() {
        mView.setImageIconAsync(Icon.createWithResource(mContext, R.drawable.big_a)).run();
        assertResizedBitmap(mView.getDrawable());
    }

    @Test
    public void nonBitmapResourceIcon_setImageIcon_fallsBackToNonResizingLoad() {
        mView.setImageIcon(Icon.createWithResource(mContext, R.drawable.custom_drawable));
        assertThat(mView.getDrawable()).isInstanceOf(InsetDrawable.class);
    }

    @Test
    public void veryLargeUriIcon_setImageIcon_skipsLoadSuccessfully() {
        mView.setImageIcon(Icon.createWithContentUri(getVeryLargeResourceUri()));
        assertThat(mView.getDrawable()).isNull();
    }

    @Test
    public void veryLargeUriIcon_setImageIconAsync_skipsLoadSuccessfully() {
        mView.setImageIconAsync(Icon.createWithContentUri(getVeryLargeResourceUri())).run();
        assertThat(mView.getDrawable()).isNull();
    }

    private Uri getVeryLargeResourceUri() {
        return Uri.parse("android.resource://" + mContext.getPackageName() + "/"
                + R.drawable.test16000x16000);
    }

    private void assertResizedBitmap(Drawable drawable) {
        assertThat(drawable).isInstanceOf(BitmapDrawable.class);
        final BitmapDrawable bitmapDrawable = (BitmapDrawable) drawable;
        final int maxWidth = mContext.getResources().getDimensionPixelSize(
                com.android.internal.R.dimen.notification_big_picture_max_width);
        final int maxHeight = mContext.getResources().getDimensionPixelSize(
                com.android.internal.R.dimen.notification_big_picture_max_height);
        assertThat(bitmapDrawable.getBitmap().getWidth()).isAtMost(maxWidth);
        assertThat(bitmapDrawable.getBitmap().getHeight()).isAtMost(maxHeight);
    }
}
