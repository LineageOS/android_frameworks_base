/*
 * Copyright (C) 2020 The Android Open Source Project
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
package com.android.server.devicepolicy;

import static android.app.admin.SecurityLog.TAG_ADB_SHELL_CMD;
import static android.app.admin.SecurityLog.TAG_APP_PROCESS_START;
import static android.app.admin.SecurityLog.TAG_CERT_AUTHORITY_INSTALLED;
import static android.app.admin.SecurityLog.TAG_CERT_AUTHORITY_REMOVED;
import static android.app.admin.SecurityLog.TAG_KEY_DESTRUCTION;
import static android.app.admin.SecurityLog.TAG_KEY_GENERATED;
import static android.app.admin.SecurityLog.TAG_KEY_IMPORT;
import static android.app.admin.SecurityLog.TAG_KEY_INTEGRITY_VIOLATION;
import static android.app.admin.SecurityLog.TAG_MEDIA_MOUNT;
import static android.app.admin.SecurityLog.TAG_MEDIA_UNMOUNT;
import static android.app.admin.SecurityLog.TAG_PACKAGE_INSTALL_FAILED;
import static android.app.admin.SecurityLog.TAG_PACKAGE_UNINSTALL_FAILED;
import static android.app.admin.SecurityLog.TAG_USER_LOGIN_ATTEMPT;
import static android.app.admin.SecurityLog.TAG_USER_LOGOUT;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.app.admin.PackageDetails;
import android.app.admin.PackageDetailsCodec;
import android.app.admin.SecurityLog;
import android.app.admin.SecurityLog.SecurityEvent;
import android.app.admin.dataleakprevention.reporting.AppDestination;
import android.app.admin.dataleakprevention.reporting.AppEntity;
import android.app.admin.dataleakprevention.reporting.AppSource;
import android.app.admin.dataleakprevention.reporting.DataLeakPreventionEvent;
import android.app.admin.dataleakprevention.reporting.DataLeakPreventionEventCodec;
import android.app.admin.dataleakprevention.reporting.DataTransferPayload;
import android.app.admin.dataleakprevention.reporting.Destination;
import android.app.admin.dataleakprevention.reporting.Enforcement;
import android.app.admin.dataleakprevention.reporting.TransferAction;
import android.os.Parcel;
import android.os.UserHandle;
import android.platform.test.flag.junit.SetFlagsRule;
import android.text.TextUtils;
import android.util.EventLog;
import android.util.EventLog.Event;

import androidx.test.runner.AndroidJUnit4;

import junit.framework.AssertionFailedError;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for the DeviceOwner object that saves & loads device and policy owner information.
 *
 * <p>Run this test with:
 *
 * {@code atest FrameworksServicesTests:com.android.server.devicepolicy.SecurityEventTest}
 *
 */
@RunWith(AndroidJUnit4.class)
public class SecurityEventTest extends DpmTestBase {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    public void testSecurityEventId() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(TAG_ADB_SHELL_CMD, 0);
        }, TAG_ADB_SHELL_CMD);
        event.setId(20);
        assertThat(event.getId()).isEqualTo(20);
    }

    @Test
    public void testSecurityEventParceling() throws Exception {
        // GIVEN an event.
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(TAG_ADB_SHELL_CMD, "test");
        }, TAG_ADB_SHELL_CMD);
        // WHEN parceling the event.
        Parcel p = Parcel.obtain();
        p.writeParcelable(event, 0);
        p.setDataPosition(0);
        SecurityEvent unparceledEvent = p.readParcelable(SecurityEventTest.class.getClassLoader());
        p.recycle();
        // THEN the event state is preserved.
        assertThat(unparceledEvent.getTag()).isEqualTo(event.getTag());
        assertThat(unparceledEvent.getData()).isEqualTo(event.getData());
        assertThat(unparceledEvent.getTimeNanos()).isEqualTo(event.getTimeNanos());
        assertThat(unparceledEvent.getId()).isEqualTo(event.getId());
    }

    @Test
    public void testSecurityEventRedaction() throws Exception {
        SecurityEvent event;

        // TAG_ADB_SHELL_CMD will has the command redacted
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_ADB_SHELL_CMD, "command");
        }, TAG_ADB_SHELL_CMD);
        assertThat(TextUtils.isEmpty((String) event.getData())).isFalse();

        // TAG_MEDIA_MOUNT will have the volume label redacted (second data)
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_MEDIA_MOUNT, new Object[] {"path", "label"});
        }, TAG_MEDIA_MOUNT);
        assertThat(TextUtils.isEmpty(event.getStringData(1))).isFalse();
        assertThat(TextUtils.isEmpty(event.redact(0).getStringData(1))).isTrue();

        // TAG_MEDIA_UNMOUNT will have the volume label redacted (second data)
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_MEDIA_UNMOUNT, new Object[] {"path", "label"});
        }, TAG_MEDIA_UNMOUNT);
        assertThat(TextUtils.isEmpty(event.getStringData(1))).isFalse();
        assertThat(TextUtils.isEmpty(event.redact(0).getStringData(1))).isTrue();

        // TAG_APP_PROCESS_START will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_APP_PROCESS_START, new Object[] {"process", 12345L,
                    UserHandle.getUid(10, 123), 456, "seinfo", "hash"});
        }, TAG_APP_PROCESS_START);
        assertThat(event.redact(10)).isNotNull();
        assertThat(event.redact(11)).isNull();

        // TAG_CERT_AUTHORITY_INSTALLED will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_CERT_AUTHORITY_INSTALLED, new Object[] {1, "subject", 10});
        }, TAG_CERT_AUTHORITY_INSTALLED);
        assertThat(event.redact(10)).isNotNull();
        assertThat(event.redact(11)).isNull();

        // TAG_CERT_AUTHORITY_REMOVED will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_CERT_AUTHORITY_REMOVED, new Object[] {1, "subject", 20});
        }, TAG_CERT_AUTHORITY_REMOVED);
        assertThat(event.redact(20)).isNotNull();
        assertThat(event.redact(0)).isNull();

        // TAG_KEY_GENERATED will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_KEY_GENERATED,
                    new Object[] {1, "alias", UserHandle.getUid(0, 123)});
        }, TAG_KEY_GENERATED);
        assertThat(event.redact(0)).isNotNull();
        assertThat(event.redact(10)).isNull();

        // TAG_KEY_IMPORT will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_KEY_IMPORT,
                    new Object[] {1, "alias", UserHandle.getUid(1, 123)});
        }, TAG_KEY_IMPORT);
        assertThat(event.redact(1)).isNotNull();
        assertThat(event.redact(10)).isNull();

        // TAG_KEY_DESTRUCTION will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_KEY_DESTRUCTION,
                    new Object[] {1, "alias", UserHandle.getUid(2, 123)});
        }, TAG_KEY_DESTRUCTION);
        assertThat(event.redact(2)).isNotNull();
        assertThat(event.redact(10)).isNull();

        // TAG_KEY_INTEGRITY_VIOLATION will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_KEY_INTEGRITY_VIOLATION,
                    new Object[] {"alias", UserHandle.getUid(2, 123)});
        }, TAG_KEY_INTEGRITY_VIOLATION);
        assertThat(event.redact(2)).isNotNull();
        assertThat(event.redact(10)).isNull();

        // TAG_USER_LOGOUT will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_USER_LOGOUT, 10);
        }, TAG_USER_LOGOUT);
        assertThat(event.getData()).isEqualTo(UserHandle.of(10));
        assertThat(event.redact(10)).isNotNull();
        assertThat(event.redact(11)).isNull();

        // TAG_USER_LOGIN_ATTEMPT will be fully redacted if user does not match
        event = createEvent(() -> {
            EventLog.writeEvent(TAG_USER_LOGIN_ATTEMPT,
                    new Object[] {/* userId */ 10, /* status */ 1});
        }, TAG_USER_LOGIN_ATTEMPT);
        assertThat((Object[]) event.getData())
                .asList()
                .containsExactly(UserHandle.of(10), 1)
                .inOrder();
        assertThat(event.redact(10)).isNotNull();
        assertThat(event.redact(11)).isNull();

        // TAG_PACKAGE_INSTALL_FAILED will be fully redacted if user does not match
        PackageDetails failedEvent =
                new PackageDetails.Builder("com.test").setVersionCode(1L).build();
        String encodedFailedEvent = PackageDetailsCodec.encode(failedEvent);
        event =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    TAG_PACKAGE_INSTALL_FAILED,
                                    new Object[] {10, encodedFailedEvent});
                        },
                        TAG_PACKAGE_INSTALL_FAILED);
        assertThat(event.getData()).isInstanceOf(Object[].class);
        assertThat(event.redact(10)).isNotNull();
        assertThat(event.redact(11)).isNull();

        // TAG_PACKAGE_UNINSTALL_FAILED will be fully redacted if user does not match
        event =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    TAG_PACKAGE_UNINSTALL_FAILED,
                                    new Object[] {10, encodedFailedEvent});
                        },
                        TAG_PACKAGE_UNINSTALL_FAILED);
        assertThat(event.getData()).isInstanceOf(Object[].class);
        assertThat(event.redact(10)).isNotNull();
        assertThat(event.redact(11)).isNull();
    }

    @Test
    public void testSecurityEventUserLogoutInvalid() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(TAG_USER_LOGOUT, -5);
        }, TAG_USER_LOGOUT);

        assertThat(event.getData()).isEqualTo(UserHandle.of(UserHandle.USER_NULL));
        assertThat(event.redact(UserHandle.USER_NULL)).isNotNull();
        assertThat(event.redact(10)).isNotNull();
    }

    @Test
    public void testSecurityEventGetData_ValidType_ReturnsCastedPayload() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(TAG_ADB_SHELL_CMD, 12345);
        }, TAG_ADB_SHELL_CMD);

        Integer result = event.getData(Integer.class);
        assertThat(result).isEqualTo(12345);
    }

    @Test
    public void testSecurityEventGetData_InvalidType_ThrowsClassCastException() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(TAG_ADB_SHELL_CMD, "test_string");
        }, TAG_ADB_SHELL_CMD);

        assertThrows(ClassCastException.class, () -> {
            event.getData(Integer.class);
        });
    }

    @Test
    public void testDataLeakPreventionEvent_encodeDecodeRoundtrip() throws Exception {
        mSetFlagsRule.enableFlags(
                android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        // Construct a valid DLP event matching the exact codec test templates
        List<AppEntity> sourceApps = new ArrayList<>();
        sourceApps.add(new AppEntity("com.test.app1"));

        DataLeakPreventionEvent originalEvent = new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(12345L))
                .setUserId(10)
                .setRuleId("test-rule")
                .setSource(new AppSource(sourceApps))
                .setTransferAction(new TransferAction(TransferAction.ACTION_TYPE_COPY_PASTE))
                .setDestination(new AppDestination(new AppEntity("com.test.dest"),
                        Destination.USER_AFFILIATED_STATE_SELF))
                .setPayload(new DataTransferPayload(new ArrayList<>()))
                .setEnforcement(new Enforcement(Enforcement.VERDICT_BLOCKED))
                .build();

        // Emits the event to the live EventLog buffer and parses it back!
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(SecurityLog.TAG_DATA_LEAK_PREVENTION_EVENT,
                    DataLeakPreventionEventCodec.encode(originalEvent));
        }, SecurityLog.TAG_DATA_LEAK_PREVENTION_EVENT);

        DataLeakPreventionEvent decodedEvent = event.getData(DataLeakPreventionEvent.class);

        // Assert identical values. DataLeakPreventionEvent already implements equals.
        assertThat(decodedEvent).isEqualTo(originalEvent);
    }

    @Test
    public void testDataLeakPreventionEvent_encodeDecodeRoundtripWithNullByte() throws Exception {
        mSetFlagsRule.enableFlags(
                android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);

        List<AppEntity> sourceApps = new ArrayList<>();
        sourceApps.add(new AppEntity("com.test.app1\0withnull"));

        android.app.admin.dataleakprevention.reporting.PlainTextItem plainTextItem =
                new android.app.admin.dataleakprevention.reporting.PlainTextItem.Builder()
                .setSizeBytes(100L)
                .setSha256Hash(new byte[] { 1, 0, 3, 0, 5, 6, 7 })
                .setSensitive(true)
                .build();

        List<android.app.admin.dataleakprevention.reporting.DataTransferItem> items =
                new ArrayList<>();
        items.add(plainTextItem);
        DataTransferPayload payload = new DataTransferPayload(items);

        DataLeakPreventionEvent originalEvent = new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(12345L))
                .setUserId(10)
                .setRuleId("test-rule\0-id")
                .setSource(new AppSource(sourceApps))
                .setTransferAction(new TransferAction(TransferAction.ACTION_TYPE_COPY_PASTE))
                .setDestination(new AppDestination(new AppEntity("com.test.dest"),
                        Destination.USER_AFFILIATED_STATE_SELF))
                .setPayload(payload)
                .setEnforcement(new Enforcement(Enforcement.VERDICT_BLOCKED))
                .build();

        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(SecurityLog.TAG_DATA_LEAK_PREVENTION_EVENT,
                    DataLeakPreventionEventCodec.encode(originalEvent));
        }, SecurityLog.TAG_DATA_LEAK_PREVENTION_EVENT);

        DataLeakPreventionEvent decodedEvent = event.getData(DataLeakPreventionEvent.class);

        assertThat(decodedEvent).isEqualTo(originalEvent);
    }

    @Test
    public void testDataLeakPreventionEvent_oversizedPayloadThrows() throws Exception {
        mSetFlagsRule.enableFlags(
                android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION);
        // Construct a massive string of 4000+ characters to guarantee byte limits are exceeded
        String giantString = new String(new char[4500]).replace('\0', 'A');

        List<AppEntity> sourceApps = new ArrayList<>();
        sourceApps.add(new AppEntity("com.test.app1"));

        DataLeakPreventionEvent giantEvent = new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(12345L))
                .setUserId(10)
                .setRuleId(giantString)
                .setSource(new AppSource(sourceApps))
                .setTransferAction(new TransferAction(TransferAction.ACTION_TYPE_COPY_PASTE))
                .setDestination(new AppDestination(new AppEntity("com.test.dest"),
                        Destination.USER_AFFILIATED_STATE_SELF))
                .setPayload(new DataTransferPayload(new ArrayList<>()))
                .setEnforcement(new Enforcement(Enforcement.VERDICT_BLOCKED))
                .build();

        assertThrows(IllegalArgumentException.class, () -> {
            SecurityLog.writeDataLeakPreventionEvent(giantEvent);
        });
    }

    @Test
    public void testSecurityEventPackageInstallFailed() throws Exception {
        PackageDetails details =
                new PackageDetails.Builder("com.test.install.fail")
                        .setVersionCode(100L)
                        .build();
        String payload = PackageDetailsCodec.encode(details);

        SecurityEvent event =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_PACKAGE_INSTALL_FAILED,
                                    new Object[] {10, payload});
                        },
                        SecurityLog.TAG_PACKAGE_INSTALL_FAILED);

        Object data = event.getData();
        assertThat(data).isInstanceOf(Object[].class);
        Object[] array = (Object[]) data;
        assertThat(array.length).isEqualTo(2);
        assertThat(array[0]).isEqualTo(UserHandle.of(10));
        assertThat(array[1]).isEqualTo(details);
    }

    @Test
    public void testSecurityEventPackageUninstallFailed() throws Exception {
        PackageDetails details =
                new PackageDetails.Builder("com.test.uninstall.fail")
                        .setVersionCode(200L)
                        .build();
        String payload = PackageDetailsCodec.encode(details);

        SecurityEvent event =
                createEvent(
                        () -> {
                            EventLog.writeEvent(
                                    SecurityLog.TAG_PACKAGE_UNINSTALL_FAILED,
                                    new Object[] {12, payload});
                        },
                        SecurityLog.TAG_PACKAGE_UNINSTALL_FAILED);

        Object data = event.getData();
        assertThat(data).isInstanceOf(Object[].class);
        Object[] array = (Object[]) data;
        assertThat(array.length).isEqualTo(2);
        assertThat(array[0]).isEqualTo(UserHandle.of(12));
        assertThat(array[1]).isEqualTo(details);
    }

    @Test
    public void testSecurityEventRedactionNonUserSpecific() throws Exception {
        SecurityEvent event = createEvent(() -> {
            EventLog.writeEvent(TAG_ADB_SHELL_CMD, "command");
        }, TAG_ADB_SHELL_CMD);

        // When canAccessNonUserSpecificEvent is true, the event is accessible.
        assertThat(event.redact(true, 0)).isNotNull();
        // When canAccessNonUserSpecificEvent is false, the event is fully redacted (null).
        assertThat(event.redact(false, 0)).isNull();
    }

    /**
     * Creates an Event object. Only the native code has the serialization and deserialization logic
     * so need to actually emit a real log in order to generate the object.
     */
    private SecurityEvent createEvent(Runnable generator, int expectedTag) throws Exception {
        Long markerData = System.currentTimeMillis();
        EventLog.writeEvent(expectedTag, markerData);
        generator.run();

        List<Event> events = new ArrayList<>();
        // Give the message some time to show up in the log
        Thread.sleep(20);
        EventLog.readEvents(new int[] {expectedTag}, events);

        for (int i = 0; i < events.size() - 1; i++) {
            if (markerData.equals(events.get(i).getData())) {
                return new SecurityEvent(0, events.get(i + 1).getBytes());
            }
        }
        throw new AssertionFailedError("Unable to locate marker event");
    }
}
