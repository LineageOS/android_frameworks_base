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

package com.android.server.notification;

import static android.app.NotificationManager.IMPORTANCE_HIGH;
import static android.media.AudioAttributes.USAGE_NOTIFICATION;
import static android.provider.Settings.System.DEFAULT_RINGTONE_URI;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Flags;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.notification.StatusBarNotification;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.UiServiceTestCase;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_NM_CONTEXTUAL_DISPLAY_LAUNCH)
public class AutogroupExtractorTest extends UiServiceTestCase {
    @Mock
    GroupHelper mGroupHelper;
    @Mock
    NotificationManagerPrivate mNmPrivate;
    @Mock
    RankingConfig mRankingConfig;

    AutogroupExtractor underTest;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Before
    public void before() throws PackageManager.NameNotFoundException {
        MockitoAnnotations.initMocks(this);

        underTest = new AutogroupExtractor();
        underTest.setGroupHelper(mGroupHelper);
        underTest.setConfig(mRankingConfig);
        underTest.setNotificationManagerPrivate(mNmPrivate);
    }

    @Test
    public void testApplyAutogroup_autogroupLater() {
        when(mGroupHelper.onNotificationPosted(any(), anyBoolean())).thenReturn(false);

        NotificationRecord r = generateRecord();
        RankingReconsideration consider = underTest.process(null, r);

        consider.applyChangesLocked(r);

        verify(mGroupHelper).onNotificationPostedWithDelay(eq(r), any(), any());
    }

    @Test
    public void testApplyAutogroup_newNotification_onlyProccessesOnce() {
        when(mGroupHelper.onNotificationPosted(any(), anyBoolean())).thenReturn(true);

        NotificationRecord r = generateRecord();
        underTest.process(null, r);
        verify(mGroupHelper, times(1)).onNotificationPosted(any(), anyBoolean());
        underTest.process(null, r);
        verify(mGroupHelper, times(1)).onNotificationPosted(any(), anyBoolean());
    }

    @Test
    public void testApplyAutogroup_newNotification_groupNow() {
        when(mGroupHelper.onNotificationPosted(any(), anyBoolean())).thenReturn(true);

        NotificationRecord r = generateRecord();
        assertThat(underTest.process(null, r)).isNull();

        verify(mGroupHelper).onNotificationPosted(any(), anyBoolean());
    }

    private NotificationRecord generateRecord() {
        NotificationChannel channel = new NotificationChannel("a", "a", IMPORTANCE_HIGH);
        channel.setSound(DEFAULT_RINGTONE_URI,
                new AudioAttributes.Builder().setUsage(USAGE_NOTIFICATION).build());
        final Notification.Builder builder = new Notification.Builder(getContext())
                .setContentTitle("foo")
                .setSmallIcon(android.R.drawable.sym_def_app_icon)
                .setGroup("boo");
        Notification n = builder.build();
        StatusBarNotification sbn = new StatusBarNotification(mPkg, mPkg, 0, "", mUid,
                0, n, UserHandle.ALL, null, System.currentTimeMillis());
       return new NotificationRecord(getContext(), sbn, channel);
    }
}
