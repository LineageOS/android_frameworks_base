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

package android.app.admin.dataleakprevention.reporting;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(AndroidJUnit4.class)
public class DataLeakPreventionEventCodecTest {

    @Test
    public void testCodecSerialization_CopyPasteEvent() throws Exception {
        DataLeakPreventionEvent event = createCopyPasteEvent();
        String serialized = DataLeakPreventionEventCodec.encode(event);
        assertNotNull(serialized);
        assertTrue(serialized.length() > 0);
        DataLeakPreventionEvent decoded = DataLeakPreventionEventCodec.decode(serialized);
        assertEquals(
                TransferAction.ACTION_TYPE_COPY_PASTE, decoded.getTransferAction().getActionType());
        assertEquals(event, decoded);
    }

    @Test
    public void testCodecSerialization_IntentShareEvent() throws Exception {
        DataLeakPreventionEvent event = createIntentShareEvent();
        String serialized = DataLeakPreventionEventCodec.encode(event);
        assertNotNull(serialized);
        assertTrue(serialized.length() > 0);
        DataLeakPreventionEvent decoded = DataLeakPreventionEventCodec.decode(serialized);
        assertEquals(
                TransferAction.ACTION_TYPE_INTENT_SHARE,
                decoded.getTransferAction().getActionType());
        assertEquals(event, decoded);
    }

    @Test
    public void testCodecSerialization_IntentShareResultEvent() throws Exception {
        DataLeakPreventionEvent event = createIntentShareResultEvent();
        String serialized = DataLeakPreventionEventCodec.encode(event);
        assertNotNull(serialized);
        assertTrue(serialized.length() > 0);
        DataLeakPreventionEvent decoded = DataLeakPreventionEventCodec.decode(serialized);
        assertEquals(
                TransferAction.ACTION_TYPE_INTENT_SHARE_RESULT,
                decoded.getTransferAction().getActionType());
        assertEquals(event, decoded);
    }

    @Test
    public void testCodecSerialization_ScreenCaptureImageEvent() throws Exception {
        DataLeakPreventionEvent event = createScreenCaptureImageEvent();
        String serialized = DataLeakPreventionEventCodec.encode(event);
        assertNotNull(serialized);
        assertTrue(serialized.length() > 0);
        DataLeakPreventionEvent decoded = DataLeakPreventionEventCodec.decode(serialized);
        assertEquals(
                TransferAction.ACTION_TYPE_SCREEN_CAPTURE_IMAGE,
                decoded.getTransferAction().getActionType());
        assertEquals(event, decoded);
    }

    @Test
    public void testCodecSerialization_ScreenCaptureVideoEvent() throws Exception {
        DataLeakPreventionEvent event = createScreenCaptureVideoEvent();
        String serialized = DataLeakPreventionEventCodec.encode(event);
        assertNotNull(serialized);
        assertTrue(serialized.length() > 0);
        DataLeakPreventionEvent decoded = DataLeakPreventionEventCodec.decode(serialized);
        assertEquals(
                TransferAction.ACTION_TYPE_SCREEN_CAPTURE_VIDEO,
                decoded.getTransferAction().getActionType());
        assertEquals(event, decoded);
    }

    private DataLeakPreventionEvent createCopyPasteEvent() {
        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(12345L))
                .setUserId(10)
                .setRuleId("test-rule-id-cp")
                .setSource(createAppSource())
                .setTransferAction(new TransferAction(TransferAction.ACTION_TYPE_COPY_PASTE))
                .setDestination(createAppDestination())
                .setPayload(createDataTransferPayload())
                .setEnforcement(new Enforcement(Enforcement.VERDICT_BLOCKED))
                .build();
    }

    private DataLeakPreventionEvent createIntentShareEvent() {
        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(22345L))
                .setUserId(11)
                .setRuleId("test-rule-id-is")
                .setSource(createAppSource())
                .setTransferAction(new TransferAction(TransferAction.ACTION_TYPE_INTENT_SHARE))
                .setDestination(createStorageDestination())
                .setPayload(createDataTransferPayload())
                .setEnforcement(new Enforcement(Enforcement.VERDICT_ALLOWED))
                .build();
    }

    private DataLeakPreventionEvent createIntentShareResultEvent() {
        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(22346L))
                .setUserId(11)
                .setRuleId("test-rule-id-isr")
                .setSource(createAppSource())
                .setTransferAction(
                        new TransferAction(TransferAction.ACTION_TYPE_INTENT_SHARE_RESULT))
                .setDestination(createStorageDestination())
                .setPayload(createDataTransferPayload())
                .setEnforcement(new Enforcement(Enforcement.VERDICT_ALLOWED))
                .build();
    }

    private DataLeakPreventionEvent createScreenCaptureImageEvent() {
        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(32345L))
                .setUserId(12)
                .setRuleId("test-rule-id-image")
                .setSource(createAppSource())
                .setTransferAction(
                        new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE_IMAGE))
                .setDestination(createStorageDestination())
                .setPayload(createScreenCaptureImagePayload())
                .setEnforcement(new Enforcement(Enforcement.VERDICT_BLOCKED))
                .build();
    }

    private DataLeakPreventionEvent createScreenCaptureVideoEvent() {
        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(java.time.Instant.ofEpochMilli(42345L))
                .setUserId(13)
                .setRuleId("test-rule-id-video")
                .setSource(createAppSource())
                .setTransferAction(
                        new TransferAction(TransferAction.ACTION_TYPE_SCREEN_CAPTURE_VIDEO))
                .setDestination(createStorageDestination())
                .setPayload(createScreenCaptureVideoPayload())
                .setEnforcement(new Enforcement(Enforcement.VERDICT_BLOCKED))
                .build();
    }

    private Source createAppSource() {
        List<AppEntity> sourceApps = new ArrayList<>();
        sourceApps.add(new AppEntity("com.test.app1"));
        return new AppSource(sourceApps);
    }

    private Destination createAppDestination() {
        return new AppDestination(
                new AppEntity("com.test.dest"), Destination.USER_AFFILIATED_STATE_SELF);
    }

    private Destination createStorageDestination() {
        return new StorageDestination(
                new StorageEntity.Builder(StorageEntity.STORAGE_TYPE_PORTABLE)
                        .setUri(android.net.Uri.parse("content://storage"))
                        .setVendorId("123")
                        .setProductId("456")
                        .build(),
                Destination.USER_AFFILIATED_STATE_OTHER);
    }

    private Payload createDataTransferPayload() {
        List<DataTransferItem> items = new ArrayList<>();
        items.add(
                new PlainTextItem.Builder()
                        .setSizeBytes(100L)
                        .setSha256Hash(new byte[] {3, 2, 1})
                        .setSensitive(true)
                        .build());
        return new DataTransferPayload(items);
    }

    private Payload createScreenCaptureImagePayload() {
        List<ScreenCaptureItem> items = new ArrayList<>();
        items.add(
                new ScreenCaptureItem.Builder()
                        .setPackageName("com.example.MainActivity")
                        .setElementType(ScreenCaptureItem.ELEMENT_TYPE_APP_WINDOW)
                        .build());
        return new ScreenCaptureImagePayload.Builder().setItems(items).build();
    }

    private Payload createScreenCaptureVideoPayload() {
        List<ScreenCaptureItem> items = new ArrayList<>();
        items.add(
                new ScreenCaptureItem.Builder()
                        .setPackageName("com.example.MainActivity")
                        .setElementType(ScreenCaptureItem.ELEMENT_TYPE_APP_WINDOW)
                        .build());
        return new ScreenCaptureVideoPayload.Builder()
                .setItems(items)
                .setEventType(ScreenCaptureVideoPayload.SESSION_EVENT_TYPE_START)
                .setSessionId("test-session")
                .build();
    }
}
