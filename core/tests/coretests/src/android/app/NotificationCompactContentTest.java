/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.app;

import static android.app.Notification.EXTRA_PREFER_SMALL_ICON;

import static com.google.common.truth.Truth.assertThat;

import android.app.Notification.BasicCompactContent;
import android.app.Notification.CompactIcon;
import android.app.Notification.CompactText;
import android.app.Notification.Metric;
import android.app.Notification.Metric.FixedText;
import android.app.Notification.Metric.MetricValue;
import android.app.Notification.Metric.TimeDifference;
import android.app.Notification.MetricStyle;
import android.app.Notification.ResolvedBasicCompactContent;
import android.app.Notification.ResolvedCompactContent;
import android.app.Notification.ResolvedCompactIcon;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Parcel;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.frameworks.coretests.R;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.time.Instant;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@Presubmit
@EnableFlags(Flags.FLAG_API_METRIC_STYLE)
public class NotificationCompactContentTest {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private final Context mContext =
            InstrumentationRegistry.getInstrumentation().getContext();

    @Test
    @DisableFlags(Flags.FLAG_API_NOTIFICATION_CHIP)
    public void resolveCompactContent_withFlagOff_doesNotUseCompactContent() {

        Notification n = new Notification.Builder(mContext, "channel")
                .setShortCriticalText("should use this")
                .setCompactContent(
                        new BasicCompactContent(
                                CompactIcon.auto(),
                                CompactText.fromMetricValue(new FixedText("and not this"))))
                .build();
        ResolvedCompactContent resolved = n.resolveCompactContent(mContext);

        assertThat(resolved).isInstanceOf(ResolvedBasicCompactContent.class);
        MetricValue resolvedText = ((ResolvedBasicCompactContent) resolved).getText();
        assertThat(resolvedText).isInstanceOf(FixedText.class);
        assertThat(((FixedText) resolvedText).getValue().toString()).isEqualTo("should use this");
    }

    @Test
    @EnableFlags(Flags.FLAG_API_NOTIFICATION_CHIP)
    public void resolveCompactContent_withFlagOn_usesCompactContent() {

        Notification n = new Notification.Builder(mContext, "channel")
                .setCompactContent(
                        new BasicCompactContent(
                                CompactIcon.auto(),
                                CompactText.fromMetricValue(new FixedText("should use this"))))
                .setShortCriticalText("and not this")
                .build();
        ResolvedCompactContent resolved = n.resolveCompactContent(mContext);

        assertThat(resolved).isInstanceOf(ResolvedBasicCompactContent.class);
        MetricValue resolvedText = ((ResolvedBasicCompactContent) resolved).getText();
        assertThat(resolvedText).isInstanceOf(FixedText.class);
        assertThat(((FixedText) resolvedText).getValue().toString()).isEqualTo("should use this");
    }

    @Test
    @EnableFlags(Flags.FLAG_API_NOTIFICATION_CHIP)
    public void resolveCompactContent_trashInBasicCompactContent_noCrashAndEmptyChip()
            throws Exception {
        CompactIcon trashyIcon = CompactIcon.useSmallIcon();
        java.lang.reflect.Field field = trashyIcon.getClass().getDeclaredField("mWhich");
        field.setAccessible(true);
        field.setInt(trashyIcon, 3);

        Notification n = new Notification.Builder(mContext, "channel")
                .setWhen(System.currentTimeMillis())
                .setShortCriticalText("fallback")
                .setCompactContent(
                        new BasicCompactContent(trashyIcon, CompactText.useWhenAsTimeRemaining()))
                .build();
        ResolvedCompactContent resolved = n.resolveCompactContent(mContext);

        // No crash, and using short critical text although trashy had asked for "when".
        assertThat(resolved).isInstanceOf(ResolvedBasicCompactContent.class);
        MetricValue resolvedText = ((ResolvedBasicCompactContent) resolved).getText();
        assertThat(resolvedText).isInstanceOf(FixedText.class);
        assertThat(((FixedText) resolvedText).getValue().toString()).isEqualTo("fallback");
    }

    @Test
    public void resolveCompactContent_default_choosesSmallIcon() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setSmallIcon(Icon.createWithResource("pkg", R.drawable.ic_call_answer))
                        .build();

        ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);

        assertThat(resolved.getIcon().getSource()).isEqualTo(ResolvedCompactIcon.SOURCE_SMALL_ICON);
        assertThat(resolved.getIcon().getIcon()).isNotNull();
        assertThat(resolved.getIcon().getIcon().getResId()).isEqualTo(R.drawable.ic_call_answer);
    }

    @Test
    @DisableFlags(Flags.FLAG_APP_ICON_IN_HEADLINE_ALLOWED)
    public void resolveCompactContent_prefersAppIcon_ifFlagDisabled_choosesSmallIcon() {
        Bundle preferAppIcon = new Bundle();
        preferAppIcon.putBoolean(EXTRA_PREFER_SMALL_ICON, false);
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setSmallIcon(Icon.createWithResource("pkg", R.drawable.ic_call_answer))
                        .addExtras(preferAppIcon)
                        .build();
        ApplicationInfo appInfo = new ApplicationInfo(mContext.getApplicationInfo());
        appInfo.icon = R.drawable.custom_drawable;
        Notification.addFieldsFromContext(appInfo, n);

        ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);

        assertThat(resolved.getIcon().getSource()).isEqualTo(ResolvedCompactIcon.SOURCE_SMALL_ICON);
        assertThat(resolved.getIcon().getIcon()).isNotNull();
        assertThat(resolved.getIcon().getIcon().getResId()).isEqualTo(R.drawable.ic_call_answer);
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_ICON_IN_HEADLINE_ALLOWED)
    public void resolveCompactContent_prefersAppIcon_choosesAppIcon() {
        Bundle preferAppIcon = new Bundle();
        preferAppIcon.putBoolean(EXTRA_PREFER_SMALL_ICON, false);
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setSmallIcon(Icon.createWithResource("pkg", R.drawable.ic_call_answer))
                        .addExtras(preferAppIcon)
                        .build();
        ApplicationInfo appInfo = new ApplicationInfo(mContext.getApplicationInfo());
        appInfo.icon = R.drawable.custom_drawable;
        Notification.addFieldsFromContext(appInfo, n);

        ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);

        assertThat(resolved.getIcon().getSource()).isEqualTo(
                ResolvedCompactIcon.SOURCE_PACKAGE_APP_ICON);
        assertThat(resolved.getIcon().getIcon()).isNotNull();
        assertThat(resolved.getIcon().getIcon().getResId()).isEqualTo(R.drawable.custom_drawable);
    }

    @Test
    public void resolveCompactContent_prefersSmallIcon_choosesSmallIcon() {
        Bundle preferSmallIcon = new Bundle();
        preferSmallIcon.putBoolean(EXTRA_PREFER_SMALL_ICON, true);
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setSmallIcon(Icon.createWithResource("pkg", R.drawable.ic_call_answer))
                        .addExtras(preferSmallIcon)
                        .build();
        ApplicationInfo appInfo = new ApplicationInfo(mContext.getApplicationInfo());
        appInfo.icon = R.drawable.custom_drawable;
        Notification.addFieldsFromContext(appInfo, n);

        ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);

        assertThat(resolved.getIcon().getSource()).isEqualTo(ResolvedCompactIcon.SOURCE_SMALL_ICON);
        assertThat(resolved.getIcon().getIcon()).isNotNull();
        assertThat(resolved.getIcon().getIcon().getResId()).isEqualTo(R.drawable.ic_call_answer);
    }

    @Test
    public void resolveCompactContent_default_choosesShortCriticalText() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setShortCriticalText("Short")
                        .setStyle(
                                new MetricStyle()
                                        .addMetric(new Metric(new FixedText("1"), "L1"))
                                        .addMetric(new Metric(new FixedText("2"), "L2")))
                        .setUsesChronometer(true)
                        .setChronometerCountDown(true)
                        .setWhen(12345L)
                        .setShowWhen(true)
                        .build();

        FixedText resolvedText = resolveBasicCompactContentText(n, FixedText.class);

        assertThat(resolvedText.getValue().toString()).isEqualTo("Short");
    }

    @Test
    public void resolveCompactContent_default_choosesShortCriticalTextEvenIfEmpty() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setShortCriticalText("")
                        .setStyle(
                                new MetricStyle()
                                        .addMetric(new Metric(new FixedText("1"), "L1"))
                                        .addMetric(new Metric(new FixedText("2"), "L2")))
                        .setUsesChronometer(true)
                        .setChronometerCountDown(true)
                        .setWhen(12345L)
                        .setShowWhen(true)
                        .build();

        FixedText resolvedText = resolveBasicCompactContentText(n, FixedText.class);

        assertThat(resolvedText.getValue().toString()).isEmpty();
    }

    @Test
    public void resolveCompactContent_default_choosesCriticalMetric() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setStyle(
                                new MetricStyle()
                                        .addMetric(new Metric(new FixedText("1"), "L1"))
                                        .addMetric(new Metric(new FixedText("2"), "L2"))
                                        .setCriticalMetric(1))
                        .setUsesChronometer(true)
                        .setChronometerCountDown(true)
                        .setWhen(12345L)
                        .setShowWhen(true)
                        .build();

        FixedText resolvedText = resolveBasicCompactContentText(n, FixedText.class);

        assertThat(resolvedText.getValue().toString()).isEqualTo("2");
    }

    @Test
    public void resolveCompactContent_default_choosesFirstMetric() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setStyle(
                                new MetricStyle()
                                        .addMetric(new Metric(new FixedText("1"), "L1"))
                                        .addMetric(new Metric(new FixedText("2"), "L2")))
                        .setUsesChronometer(true)
                        .setChronometerCountDown(true)
                        .setWhen(12345L)
                        .setShowWhen(true)
                        .build();

        FixedText resolvedText = resolveBasicCompactContentText(n, FixedText.class);

        assertThat(resolvedText.getValue().toString()).isEqualTo("1");
    }

    @Test
    public void resolveCompactContent_default_choosesWhenAsChronometer() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setUsesChronometer(true)
                        .setChronometerCountDown(false)
                        .setWhen(12345L)
                        .setShowWhen(true)
                        .build();

        TimeDifference resolvedText = resolveBasicCompactContentText(n, TimeDifference.class);

        assertThat(resolvedText.isStopwatch()).isTrue();
        assertThat(resolvedText.getZeroTime()).isEqualTo(Instant.ofEpochMilli(12345L));
        assertThat(resolvedText.getFormat()).isEqualTo(TimeDifference.FORMAT_CHRONOMETER);
    }

    @Test
    public void resolveCompactContent_default_choosesWhenAsChronometerCountdown() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setUsesChronometer(true)
                        .setChronometerCountDown(true)
                        .setWhen(12345L)
                        .setShowWhen(true)
                        .build();

        TimeDifference resolvedText = resolveBasicCompactContentText(n, TimeDifference.class);

        assertThat(resolvedText.isTimer()).isTrue();
        assertThat(resolvedText.getZeroTime()).isEqualTo(Instant.ofEpochMilli(12345L));
        assertThat(resolvedText.getFormat()).isEqualTo(TimeDifference.FORMAT_CHRONOMETER);
    }

    @Test
    public void resolveCompactContent_default_choosesWhenAsTimeRemaining() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setWhen(12345L)
                        .setShowWhen(true)
                        .build();

        TimeDifference resolvedText = resolveBasicCompactContentText(n, TimeDifference.class);

        assertThat(resolvedText.isTimer()).isTrue();
        assertThat(resolvedText.getZeroTime()).isEqualTo(Instant.ofEpochMilli(12345L));
        assertThat(resolvedText.getFormat()).isEqualTo(TimeDifference.FORMAT_ADAPTIVE);
    }

    @Test
    public void resolveCompactContent_default_choosesNothing() {
        Notification n =
                new Notification.Builder(mContext, "channel")
                        .setWhen(12345L)
                        .setShowWhen(false)
                        .build();

        ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);

        assertThat(resolved.getText()).isNull();
    }

    @NonNull
    private ResolvedBasicCompactContent resolveBasicCompactContent(Notification n) {
        ResolvedCompactContent resolved = n.resolveCompactContent(mContext);
        assertThat(resolved).isNotNull();
        assertThat(resolved).isInstanceOf(ResolvedBasicCompactContent.class);
        return (ResolvedBasicCompactContent) resolved;
    }

    @NonNull
    private <T extends Metric.MetricValue> T resolveBasicCompactContentText(
            Notification n, Class<T> metricValueType) {
        ResolvedBasicCompactContent resolvedContent = resolveBasicCompactContent(n);
        assertThat(resolvedContent.getText()).isNotNull();
        assertThat(resolvedContent.getText()).isInstanceOf(metricValueType);
        return metricValueType.cast(resolvedContent.getText());
    }

    @Test
    @EnableFlags({Flags.FLAG_API_NOTIFICATION_CHIP, Flags.FLAG_API_METRIC_STYLE})
    public void compactText_useStyleMetric_parcelsCorrectly() {
        CompactText original = CompactText.useStyleMetric(2);
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeTypedObject(original, 0);
            parcel.writeInt(0xDEADBEEF);
            parcel.setDataPosition(0);

            CompactText unparceled = parcel.readTypedObject(CompactText.CREATOR);
            assertThat(unparceled).isNotNull();
            assertThat(parcel.readInt()).isEqualTo(0xDEADBEEF);

            Notification n = new Notification.Builder(mContext, "channel")
                    .setCompactContent(new BasicCompactContent(CompactIcon.auto(), unparceled))
                    .setStyle(new MetricStyle()
                            .addMetric(new Metric(new FixedText("metric0"), "m0"))
                            .addMetric(new Metric(new FixedText("metric1"), "m1"))
                            .addMetric(new Metric(new FixedText("metric2"), "m2")))
                    .build();
            ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);
            assertThat(resolved.getText()).isInstanceOf(FixedText.class);
            assertThat(((FixedText) resolved.getText()).getValue().toString())
                    .isEqualTo("metric2");
        } finally {
            parcel.recycle();
        }
    }

    @Test
    @EnableFlags({Flags.FLAG_API_NOTIFICATION_CHIP, Flags.FLAG_API_METRIC_STYLE})
    public void compactText_useStyleMetricZero_parcelsCorrectly() {
        CompactText original = CompactText.useStyleMetric(0);
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeTypedObject(original, 0);
            parcel.writeInt(0xDEADBEEF);
            parcel.setDataPosition(0);

            CompactText unparceled = parcel.readTypedObject(CompactText.CREATOR);
            assertThat(unparceled).isNotNull();
            assertThat(parcel.readInt()).isEqualTo(0xDEADBEEF);

            Notification n = new Notification.Builder(mContext, "channel")
                    .setCompactContent(new BasicCompactContent(CompactIcon.auto(), unparceled))
                    .setStyle(new MetricStyle()
                            .addMetric(new Metric(new FixedText("metric0"), "m0"))
                            .addMetric(new Metric(new FixedText("metric1"), "m1")))
                    .build();
            ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);
            assertThat(resolved.getText()).isInstanceOf(FixedText.class);
            assertThat(((FixedText) resolved.getText()).getValue().toString())
                    .isEqualTo("metric0");
        } finally {
            parcel.recycle();
        }
    }

    @Test
    @EnableFlags({Flags.FLAG_API_NOTIFICATION_CHIP, Flags.FLAG_API_METRIC_STYLE})
    public void compactText_fromMetricValue_parcelsCorrectly() {
        CompactText original = CompactText.fromMetricValue(new FixedText("custom_val"));
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeTypedObject(original, 0);
            parcel.writeInt(0xDEADBEEF);
            parcel.setDataPosition(0);

            CompactText unparceled = parcel.readTypedObject(CompactText.CREATOR);
            assertThat(unparceled).isNotNull();
            assertThat(parcel.readInt()).isEqualTo(0xDEADBEEF);

            Notification n = new Notification.Builder(mContext, "channel")
                    .setCompactContent(new BasicCompactContent(CompactIcon.auto(), unparceled))
                    .build();
            ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);
            assertThat(resolved.getText()).isInstanceOf(FixedText.class);
            assertThat(((FixedText) resolved.getText()).getValue().toString())
                    .isEqualTo("custom_val");
        } finally {
            parcel.recycle();
        }
    }

    @Test
    @EnableFlags({Flags.FLAG_API_NOTIFICATION_CHIP, Flags.FLAG_API_METRIC_STYLE,
            Flags.FLAG_API_NOTIFICATION_SEMANTIC_STYLE})
    public void basicCompactContent_parcelingPreservesAllFields() {
        BasicCompactContent original = new BasicCompactContent(
                CompactIcon.auto(),
                CompactText.useStyleMetric(1))
                .setSemanticStyle(Notification.SEMANTIC_STYLE_CAUTION);

        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeTypedObject(original, 0);
            parcel.writeInt(0xDEADBEEF);
            parcel.setDataPosition(0);

            BasicCompactContent unparceled = parcel.readTypedObject(BasicCompactContent.CREATOR);
            assertThat(unparceled).isNotNull();
            assertThat(parcel.readInt()).isEqualTo(0xDEADBEEF);

            Notification n = new Notification.Builder(mContext, "channel")
                    .setCompactContent(unparceled)
                    .setStyle(new MetricStyle()
                            .addMetric(new Metric(new FixedText("metric0"), "m0"))
                            .addMetric(new Metric(new FixedText("metric1"), "m1")))
                    .build();
            ResolvedBasicCompactContent resolved = resolveBasicCompactContent(n);
            assertThat(resolved.getSemanticStyle())
                    .isEqualTo(Notification.SEMANTIC_STYLE_CAUTION);
            assertThat(resolved.getText()).isInstanceOf(FixedText.class);
            assertThat(((FixedText) resolved.getText()).getValue().toString())
                    .isEqualTo("metric1");
        } finally {
            parcel.recycle();
        }
    }
}
