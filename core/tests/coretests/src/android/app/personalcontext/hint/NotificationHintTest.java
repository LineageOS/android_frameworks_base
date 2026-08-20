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

package android.app.personalcontext.hint;

import static android.app.NotificationManager.IMPORTANCE_DEFAULT;
import static android.app.personalcontext.hint.ContextHintTestUtils.assertParcelUnparcel;

import static com.google.common.truth.Truth.assertThat;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.personalcontext.hint.NotificationEvent.NotificationEnqueuedEvent;
import android.app.personalcontext.hint.NotificationEvent.NotificationRemovedEvent;
import android.os.Bundle;
import android.os.UserHandle;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.notification.StatusBarNotification;
import android.service.personalcontext.Flags;

import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class NotificationHintTest {
    private static final StatusBarNotification STATUS_BAR_NOTIFICATION =
            new StatusBarNotification(
                    "pkg",
                    "opPkg",
                    0,
                    "tag",
                    0,
                    0,
                    new Notification(),
                    UserHandle.CURRENT,
                    null,
                    0);
    private static final NotificationChannel NOTIFICATION_CHANNEL =
            new NotificationChannel(
                    "TEST_CHANNEL_ID", "NotificationHintTest channel", IMPORTANCE_DEFAULT);

    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public NotificationHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testNotificationHint_enqueuedEvent_parcelUnparcel() {
        final NotificationDetails notificationDetails =
                new NotificationDetails(
                        STATUS_BAR_NOTIFICATION.getNotification(),
                        STATUS_BAR_NOTIFICATION.getPackageName(),
                        STATUS_BAR_NOTIFICATION.getPostTime(),
                        STATUS_BAR_NOTIFICATION.getKey(),
                        STATUS_BAR_NOTIFICATION.getUser());
        final NotificationEnqueuedEvent enqueuedEvent =
                new NotificationEnqueuedEvent(
                        notificationDetails, NOTIFICATION_CHANNEL);
        final Bundle serviceCompat = new Bundle();
        serviceCompat.putString("test_key", "test_value");
        final NotificationHint hint = new NotificationHint.Builder(enqueuedEvent)
                .setServiceCompat(serviceCompat)
                .build();

        final ContextHint outputHint = assertParcelUnparcel(hint);
        assertThat(outputHint).isInstanceOf(NotificationHint.class);
        final NotificationEvent outputEvent =
                ((NotificationHint) outputHint).getNotificationEvent();
        assertThat(outputEvent.getEventType()).isEqualTo(NotificationEvent.EVENT_TYPE_ENQUEUED);
        assertThat(outputEvent).isInstanceOf(NotificationEnqueuedEvent.class);

        final NotificationEnqueuedEvent outputEnqueuedEvent =
                (NotificationEnqueuedEvent) outputEvent;
        assertThat(outputEnqueuedEvent.getNotificationDetails().getKey())
                .isEqualTo(STATUS_BAR_NOTIFICATION.getKey());
        assertThat(outputEnqueuedEvent.getNotificationChannel().getId())
                .isEqualTo(NOTIFICATION_CHANNEL.getId());
        assertThat(((NotificationHint) outputHint).getServiceCompat().getString("test_key"))
                .isEqualTo("test_value");
    }



    @Test
    public void testNotificationHint_removedEvent_parcelUnparcel() {
        final NotificationDetails notificationDetails =
                new NotificationDetails(
                        STATUS_BAR_NOTIFICATION.getNotification(),
                        STATUS_BAR_NOTIFICATION.getPackageName(),
                        STATUS_BAR_NOTIFICATION.getPostTime(),
                        STATUS_BAR_NOTIFICATION.getKey(),
                        STATUS_BAR_NOTIFICATION.getUser());
        final NotificationRemovedEvent removedEvent =
                new NotificationRemovedEvent(notificationDetails);
        final NotificationHint hint = new NotificationHint.Builder(removedEvent).build();

        final ContextHint outputHint = assertParcelUnparcel(hint);
        assertThat(outputHint).isInstanceOf(NotificationHint.class);
        final NotificationEvent outputEvent =
                ((NotificationHint) outputHint).getNotificationEvent();
        assertThat(outputEvent.getEventType()).isEqualTo(NotificationEvent.EVENT_TYPE_REMOVED);
        assertThat(outputEvent).isInstanceOf(NotificationRemovedEvent.class);

        final NotificationRemovedEvent outputRemovedEvent = (NotificationRemovedEvent) outputEvent;
        assertThat(outputRemovedEvent.getNotificationDetails().getKey())
                .isEqualTo(STATUS_BAR_NOTIFICATION.getKey());
        assertThat(((NotificationHint) outputHint).getServiceCompat().isEmpty()).isTrue();
    }


}
