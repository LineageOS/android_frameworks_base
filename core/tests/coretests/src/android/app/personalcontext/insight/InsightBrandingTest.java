/*
 * Copyright 2025 The Android Open Source Project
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

package android.app.personalcontext.insight;

import static android.app.personalcontext.insight.ContextInsightTestUtils.assertParcelUnparcel;

import static com.google.common.truth.Truth.assertThat;

import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.util.SparseIntArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Set;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class InsightBrandingTest {
    @Test
    public void testIcons() {
        final Icon icon = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));

        final InsightBranding branding = new InsightBranding.Builder()
                .setIcon(InsightBranding.ICON_TYPE_LEADING, icon)
                .setIcon(InsightBranding.ICON_TYPE_TRAILING, 0, icon)
                .setIcon(InsightBranding.ICON_TYPE_TRAILING, 1, icon)
                .setIcon(InsightBranding.ICON_TYPE_TRAILING, 2, icon)
                .build();

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title").build();
        final DisplayInsight insight = new DisplayInsight(displayDetails, branding);

        ContextInsight outputInsight = assertParcelUnparcel(insight);
        final Set<InsightBranding.IconDetails> iconDetails =
                outputInsight.getBranding().getIconDetails();
        assertThat(iconDetails).hasSize(4);

        long leadingCount = iconDetails.stream()
                .filter(d -> d.getType() == InsightBranding.ICON_TYPE_LEADING).count();
        long trailingCount = iconDetails.stream()
                .filter(d -> d.getType() == InsightBranding.ICON_TYPE_TRAILING).count();

        assertThat(leadingCount).isEqualTo(1);
        assertThat(trailingCount).isEqualTo(3);

        final android.util.SparseArray<Icon> leadingIcons =
                outputInsight.getBranding().getIcons(InsightBranding.ICON_TYPE_LEADING);
        assertThat(leadingIcons.size()).isEqualTo(1);
        assertThat(leadingIcons.get(0)).isNotNull();

        final android.util.SparseArray<Icon> trailingIcons =
                outputInsight.getBranding().getIcons(InsightBranding.ICON_TYPE_TRAILING);
        assertThat(trailingIcons.size()).isEqualTo(3);
        assertThat(trailingIcons.get(0)).isNotNull();
        assertThat(trailingIcons.get(1)).isNotNull();
        assertThat(trailingIcons.get(2)).isNotNull();

        assertThat(outputInsight.getBranding().getIcons(InsightBranding.ICON_TYPE_BACKGROUND))
                .isNotNull();
        assertThat(outputInsight.getBranding()
                .getIcons(InsightBranding.ICON_TYPE_BACKGROUND).size()).isEqualTo(0);
    }

    @Test
    public void testBackground() {
        final Icon icon = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));

        final InsightBranding branding = new InsightBranding.Builder()
                .setIcon(InsightBranding.ICON_TYPE_BACKGROUND, icon)
                .build();

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title").build();
        final DisplayInsight insight = new DisplayInsight(displayDetails, branding);

        ContextInsight outputInsight = assertParcelUnparcel(insight);
        final Set<InsightBranding.IconDetails> iconDetails =
                outputInsight.getBranding().getIconDetails();
        assertThat(iconDetails).hasSize(1);

        long backgroundCount = iconDetails.stream()
                .filter(d -> d.getType() == InsightBranding.ICON_TYPE_BACKGROUND).count();

        assertThat(backgroundCount).isEqualTo(1);
    }


    @Test
    public void testReplaceIcon() {
        final Icon icon1 = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));
        final Icon icon2 = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));

        final InsightBranding branding = new InsightBranding.Builder()
                .setIcon(InsightBranding.ICON_TYPE_LEADING, 0, icon1)
                .setIcon(InsightBranding.ICON_TYPE_LEADING, 0, icon2) // Should replace icon1
                .build();

        final Set<InsightBranding.IconDetails> iconDetails = branding.getIconDetails();
        assertThat(iconDetails).hasSize(1);
        final InsightBranding.IconDetails detail = iconDetails.iterator().next();
        assertThat(detail.getIcon()).isEqualTo(icon2);
    }

    @Test
    public void testClearIcon() {
        final Icon icon = Icon.createWithBitmap(
                Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                        .copy(Bitmap.Config.HARDWARE, false));

        final InsightBranding branding = new InsightBranding.Builder()
                .setIcon(InsightBranding.ICON_TYPE_LEADING, 0, icon)
                .setIcon(InsightBranding.ICON_TYPE_LEADING, 0, null) // Should clear icon
                .build();

        assertThat(branding.getIconDetails()).isEmpty();
    }

    @Test
    public void testColors() {
        final InsightBranding branding = new InsightBranding.Builder()
                .setColor(InsightBranding.COLOR_TYPE_PRIMARY, 0xFF00FF00)
                .setColor(InsightBranding.COLOR_TYPE_SECONDARY, 0xFFFF0000)
                .build();

        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title").build();
        final DisplayInsight insight = new DisplayInsight(displayDetails, branding);

        ContextInsight outputInsight = assertParcelUnparcel(insight);
        final SparseIntArray colors = outputInsight.getBranding().getColors();
        assertThat(colors.size()).isEqualTo(2);
        assertThat(colors.get(InsightBranding.COLOR_TYPE_PRIMARY)).isEqualTo(0xFF00FF00);
        assertThat(colors.get(InsightBranding.COLOR_TYPE_SECONDARY)).isEqualTo(0xFFFF0000);
    }
}
