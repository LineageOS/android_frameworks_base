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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.PersistableBundle;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Coder/Decoder for DataLeakPreventionEvent using PersistableBundle and ISO_8859_1. */
@Hide
@RavenwoodKeepWholeClass
public final class DataLeakPreventionEventCodec {
    private static final String KEY_TRANSFER_ACTION = "transferAction";
    private static final String KEY_TIMESTAMP_MILLIS = "timestampMillis";
    private static final String KEY_USER_ID = "userId";
    private static final String KEY_RULE_ID = "ruleId";
    private static final String KEY_SOURCE = "source";
    private static final String KEY_DESTINATION = "destination";
    private static final String KEY_PAYLOAD = "payload";
    private static final String KEY_ENFORCEMENT = "enforcement";

    private static final String KEY_SIZE = "size";
    private static final String KEY_ITEM_PREFIX = "item_";
    private static final String KEY_PACKAGE_NAME = "pkg";
    private static final String KEY_TYPE = "type";
    private static final String KEY_USER_AFFILIATED_STATE = "uas";
    private static final String KEY_APP = "app";
    private static final String KEY_STORAGE = "storage";
    private static final String KEY_URI = "uri";
    private static final String KEY_VENDOR_ID = "vid";
    private static final String KEY_PRODUCT_ID = "pid";
    private static final String KEY_DATA_TRANSFER_PAYLOAD = "dt";
    private static final String KEY_SCREEN_CAPTURE_PAYLOAD = "sc";
    private static final String KEY_DATA = "data";
    private static final String KEY_SHA256_HASH = "sha256_hash";
    private static final String KEY_IS_SENSITIVE = "sens";
    private static final String KEY_MIME = "mime";
    private static final String KEY_EVENT = "event";
    private static final String KEY_SESSION_ID = "id";
    private static final String KEY_IS_REDACTED = "red";
    private static final String KEY_VERDICT = "vrd";

    private static final int DESTINATION_TYPE_APP = 1;
    private static final int DESTINATION_TYPE_STORAGE = 2;

    private static final int PAYLOAD_TYPE_DATA_TRANSFER = 1;
    private static final int PAYLOAD_TYPE_SCREEN_CAPTURE_IMAGE = 2;
    private static final int PAYLOAD_TYPE_SCREEN_CAPTURE_VIDEO = 3;

    private static final int SOURCE_TYPE_APP = 1;

    private static final int ITEM_TYPE_PLAIN_TEXT = 1;
    private static final int ITEM_TYPE_FILE = 2;

    /** Encodes the DLP event into a ISO_8859_1 string for storage. */
    public static @Nullable String encode(@NonNull DataLeakPreventionEvent event) {
        PersistableBundle pb = toBundle(event);
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            pb.writeToStream(baos);
            return new String(baos.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            return null;
        }
    }

    /** Decodes a stored ISO_8859_1 string back into a DLP event. */
    public static @Nullable DataLeakPreventionEvent decode(@NonNull String serialized) {
        try {
            byte[] bytes = serialized.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
            try (ByteArrayInputStream bais = new ByteArrayInputStream(bytes)) {
                PersistableBundle pb = PersistableBundle.readFromStream(bais);
                return fromBundle(pb);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static PersistableBundle toBundle(DataLeakPreventionEvent event) {
        PersistableBundle pb = new PersistableBundle();
        pb.putLong(KEY_TIMESTAMP_MILLIS, event.getTimestamp().toEpochMilli());
        pb.putInt(KEY_USER_ID, event.getUserId());
        if (event.getRuleId() != null) {
            pb.putString(KEY_RULE_ID, event.getRuleId());
        }
        if (event.getSource() != null) {
            pb.putPersistableBundle(KEY_SOURCE, sourceToBundle(event.getSource()));
        }
        if (event.getTransferAction() != null) {
            pb.putInt(KEY_TRANSFER_ACTION, event.getTransferAction().getActionType());
        }
        if (event.getDestination() != null) {
            pb.putPersistableBundle(KEY_DESTINATION, destToBundle(event.getDestination()));
        }
        if (event.getPayload() != null) {
            pb.putPersistableBundle(KEY_PAYLOAD, payloadToBundle(event.getPayload()));
        }
        if (event.getEnforcement() != null) {
            pb.putPersistableBundle(KEY_ENFORCEMENT, enforcementToBundle(event.getEnforcement()));
        }
        return pb;
    }

    private static DataLeakPreventionEvent fromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        int actionType = pb.getInt(KEY_TRANSFER_ACTION);
        Instant timestamp = Instant.ofEpochMilli(pb.getLong(KEY_TIMESTAMP_MILLIS));
        int userId = pb.getInt(KEY_USER_ID);
        String ruleId = pb.getString(KEY_RULE_ID);
        Source source = sourceFromBundle(pb.getPersistableBundle(KEY_SOURCE));
        TransferAction action = new TransferAction(actionType);

        Destination dest = destFromBundle(pb.getPersistableBundle(KEY_DESTINATION));
        Payload payload = payloadFromBundle(pb.getPersistableBundle(KEY_PAYLOAD));
        Enforcement enforcement = enforcementFromBundle(pb.getPersistableBundle(KEY_ENFORCEMENT));

        return new DataLeakPreventionEvent.Builder()
                .setTimestamp(timestamp)
                .setUserId(userId)
                .setRuleId(ruleId)
                .setSource(source)
                .setTransferAction(action)
                .setDestination(dest)
                .setPayload(payload)
                .setEnforcement(enforcement)
                .build();
    }

    // --- Bundle Mapping Helpers ---

    private static PersistableBundle sourceToBundle(Source source) {
        PersistableBundle pb = new PersistableBundle();
        if (source instanceof AppSource) {
            pb.putInt(KEY_TYPE, SOURCE_TYPE_APP);
            List<AppEntity> entities = ((AppSource) source).getAppEntities();
            pb.putInt(KEY_SIZE, entities.size());
            for (int i = 0; i < entities.size(); i++) {
                pb.putPersistableBundle(KEY_ITEM_PREFIX + i, appToBundle(entities.get(i)));
            }
        }
        return pb;
    }

    private static Source sourceFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        int type = pb.getInt(KEY_TYPE);
        if (type == SOURCE_TYPE_APP) {
            int size = pb.getInt(KEY_SIZE);
            List<AppEntity> list = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                list.add(appFromBundle(pb.getPersistableBundle(KEY_ITEM_PREFIX + i)));
            }
            return new AppSource(list);
        } else {
            throw new IllegalArgumentException("Unknown source type: " + type);
        }
    }

    private static PersistableBundle appToBundle(AppEntity app) {
        PersistableBundle pb = new PersistableBundle();
        pb.putString(KEY_PACKAGE_NAME, app.getPackageName());
        return pb;
    }

    private static AppEntity appFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        return new AppEntity(pb.getString(KEY_PACKAGE_NAME));
    }

    private static PersistableBundle destToBundle(Destination dest) {
        PersistableBundle pb = new PersistableBundle();
        pb.putInt(KEY_USER_AFFILIATED_STATE, dest.getUserAffiliatedState());
        if (dest instanceof AppDestination) {
            pb.putInt(KEY_TYPE, DESTINATION_TYPE_APP);
            pb.putPersistableBundle(KEY_APP, appToBundle(((AppDestination) dest).getAppEntity()));
        } else if (dest instanceof StorageDestination) {
            pb.putInt(KEY_TYPE, DESTINATION_TYPE_STORAGE);
            pb.putPersistableBundle(
                    KEY_STORAGE, storageToBundle(((StorageDestination) dest).getStorageEntity()));
        }
        return pb;
    }

    private static Destination destFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        int level = pb.getInt(KEY_USER_AFFILIATED_STATE);
        int type = pb.getInt(KEY_TYPE);
        if (type == DESTINATION_TYPE_APP) {
            return new AppDestination(appFromBundle(pb.getPersistableBundle(KEY_APP)), level);
        } else if (type == DESTINATION_TYPE_STORAGE) {
            return new StorageDestination(
                    storageFromBundle(pb.getPersistableBundle(KEY_STORAGE)), level);
        } else {
            throw new IllegalArgumentException("Unknown destination type: " + type);
        }
    }

    private static PersistableBundle storageToBundle(StorageEntity storage) {
        PersistableBundle pb = new PersistableBundle();
        pb.putInt(KEY_TYPE, storage.getStorageType());
        pb.putString(KEY_URI, storage.getUri() == null ? null : storage.getUri().toString());
        pb.putString(KEY_VENDOR_ID, storage.getVendorId());
        pb.putString(KEY_PRODUCT_ID, storage.getProductId());
        return pb;
    }

    private static StorageEntity storageFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        String uriStr = pb.getString(KEY_URI);
        return new StorageEntity.Builder(pb.getInt(KEY_TYPE))
                .setUri(uriStr == null ? null : android.net.Uri.parse(uriStr))
                .setVendorId(pb.getString(KEY_VENDOR_ID))
                .setProductId(pb.getString(KEY_PRODUCT_ID))
                .build();
    }

    private static PersistableBundle payloadToBundle(Payload payload) {
        PersistableBundle pb = new PersistableBundle();
        if (payload instanceof DataTransferPayload) {
            pb.putInt(KEY_TYPE, PAYLOAD_TYPE_DATA_TRANSFER);
            pb.putPersistableBundle(
                    KEY_DATA_TRANSFER_PAYLOAD, dataTransferToBundle((DataTransferPayload) payload));
        } else if (payload instanceof ScreenCaptureImagePayload) {
            pb.putInt(KEY_TYPE, PAYLOAD_TYPE_SCREEN_CAPTURE_IMAGE);
            pb.putPersistableBundle(
                    KEY_SCREEN_CAPTURE_PAYLOAD,
                    screenCaptureImageToBundle((ScreenCaptureImagePayload) payload));
        } else if (payload instanceof ScreenCaptureVideoPayload) {
            pb.putInt(KEY_TYPE, PAYLOAD_TYPE_SCREEN_CAPTURE_VIDEO);
            pb.putPersistableBundle(
                    KEY_SCREEN_CAPTURE_PAYLOAD,
                    screenCaptureVideoToBundle((ScreenCaptureVideoPayload) payload));
        }
        return pb;
    }

    private static Payload payloadFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        int type = pb.getInt(KEY_TYPE);
        if (type == PAYLOAD_TYPE_DATA_TRANSFER) {
            return dataTransferFromBundle(pb.getPersistableBundle(KEY_DATA_TRANSFER_PAYLOAD));
        } else if (type == PAYLOAD_TYPE_SCREEN_CAPTURE_IMAGE) {
            return screenCaptureImageFromBundle(
                    pb.getPersistableBundle(KEY_SCREEN_CAPTURE_PAYLOAD));
        } else if (type == PAYLOAD_TYPE_SCREEN_CAPTURE_VIDEO) {
            return screenCaptureVideoFromBundle(
                    pb.getPersistableBundle(KEY_SCREEN_CAPTURE_PAYLOAD));
        } else {
            throw new IllegalArgumentException("Unknown payload type: " + type);
        }
    }

    private static PersistableBundle dataTransferToBundle(DataTransferPayload dt) {
        PersistableBundle pb = new PersistableBundle();
        List<DataTransferItem> items = dt.getItems();
        pb.putInt(KEY_SIZE, items.size());
        for (int i = 0; i < items.size(); i++) {
            DataTransferItem item = items.get(i);
            PersistableBundle itemPb = new PersistableBundle();
            if (item instanceof PlainTextItem) {
                itemPb.putInt(KEY_TYPE, ITEM_TYPE_PLAIN_TEXT);
                PlainTextItem p = (PlainTextItem) item;
                PersistableBundle textPb = new PersistableBundle();
                textPb.putLong(KEY_SIZE, p.getSizeBytes());
                textPb.putString(
                        KEY_SHA256_HASH,
                        p.getSha256Hash() == null
                                ? null
                                : android.util.Base64.encodeToString(
                                        p.getSha256Hash(), android.util.Base64.NO_WRAP));
                textPb.putBoolean(KEY_IS_SENSITIVE, p.isSensitive());
                itemPb.putPersistableBundle(KEY_DATA, textPb);
            } else if (item instanceof FileItem) {
                itemPb.putInt(KEY_TYPE, ITEM_TYPE_FILE);
                FileItem f = (FileItem) item;
                PersistableBundle filePb = new PersistableBundle();
                filePb.putString(KEY_MIME, f.getMimeType());
                filePb.putLong(KEY_SIZE, f.getSizeBytes());
                filePb.putString(
                        KEY_SHA256_HASH,
                        f.getSha256Hash() == null
                                ? null
                                : android.util.Base64.encodeToString(
                                        f.getSha256Hash(), android.util.Base64.NO_WRAP));
                filePb.putString(KEY_URI, f.getUri() == null ? null : f.getUri().toString());
                itemPb.putPersistableBundle(KEY_DATA, filePb);
            }
            pb.putPersistableBundle(KEY_ITEM_PREFIX + i, itemPb);
        }
        return pb;
    }

    private static DataTransferPayload dataTransferFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        int size = pb.getInt(KEY_SIZE);
        List<DataTransferItem> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            PersistableBundle itemPb = pb.getPersistableBundle(KEY_ITEM_PREFIX + i);
            int type = itemPb.getInt(KEY_TYPE);
            if (type == ITEM_TYPE_PLAIN_TEXT) {
                PersistableBundle textPb = itemPb.getPersistableBundle(KEY_DATA);
                list.add(
                        new PlainTextItem.Builder()
                                .setSizeBytes(textPb.getLong(KEY_SIZE))
                                .setSha256Hash(
                                        textPb.getString(KEY_SHA256_HASH) == null
                                                ? null
                                                : android.util.Base64.decode(
                                                        textPb.getString(KEY_SHA256_HASH),
                                                        android.util.Base64.NO_WRAP))
                                .setSensitive(textPb.getBoolean(KEY_IS_SENSITIVE))
                                .build());
            } else if (type == ITEM_TYPE_FILE) {
                PersistableBundle filePb = itemPb.getPersistableBundle(KEY_DATA);
                list.add(
                        new FileItem.Builder()
                                .setMimeType(filePb.getString(KEY_MIME))
                                .setSizeBytes(filePb.getLong(KEY_SIZE))
                                .setSha256Hash(
                                        filePb.getString(KEY_SHA256_HASH) == null
                                                ? null
                                                : android.util.Base64.decode(
                                                        filePb.getString(KEY_SHA256_HASH),
                                                        android.util.Base64.NO_WRAP))
                                .setUri(
                                        filePb.getString(KEY_URI) == null
                                                ? null
                                                : android.net.Uri.parse(filePb.getString(KEY_URI)))
                                .build());
            } else {
                throw new IllegalArgumentException("Unknown data transfer item type: " + type);
            }
        }
        return new DataTransferPayload(list);
    }

    private static PersistableBundle screenCaptureImageToBundle(ScreenCaptureImagePayload sc) {
        PersistableBundle pb = new PersistableBundle();
        List<ScreenCaptureItem> items = sc.getItems();
        pb.putInt(KEY_SIZE, items.size());
        for (int i = 0; i < items.size(); i++) {
            ScreenCaptureItem item = items.get(i);
            PersistableBundle itemPb = new PersistableBundle();
            itemPb.putString(KEY_PACKAGE_NAME, item.getPackageName());
            itemPb.putInt(KEY_TYPE, item.getElementType());
            itemPb.putBoolean(KEY_IS_REDACTED, item.isRedacted());
            pb.putPersistableBundle(KEY_ITEM_PREFIX + i, itemPb);
        }
        return pb;
    }

    private static ScreenCaptureImagePayload screenCaptureImageFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        int size = pb.getInt(KEY_SIZE);
        List<ScreenCaptureItem> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            PersistableBundle itemPb = pb.getPersistableBundle(KEY_ITEM_PREFIX + i);
            list.add(
                    new ScreenCaptureItem.Builder()
                            .setPackageName(itemPb.getString(KEY_PACKAGE_NAME))
                            .setElementType(itemPb.getInt(KEY_TYPE))
                            .setRedacted(itemPb.getBoolean(KEY_IS_REDACTED))
                            .build());
        }
        return new ScreenCaptureImagePayload.Builder().setItems(list).build();
    }

    private static PersistableBundle screenCaptureVideoToBundle(ScreenCaptureVideoPayload sc) {
        PersistableBundle pb = new PersistableBundle();
        pb.putInt(KEY_EVENT, sc.getEventType());
        pb.putString(KEY_SESSION_ID, sc.getSessionId());
        List<ScreenCaptureItem> items = sc.getItems();
        pb.putInt(KEY_SIZE, items.size());
        for (int i = 0; i < items.size(); i++) {
            ScreenCaptureItem item = items.get(i);
            PersistableBundle itemPb = new PersistableBundle();
            itemPb.putString(KEY_PACKAGE_NAME, item.getPackageName());
            itemPb.putInt(KEY_TYPE, item.getElementType());
            itemPb.putBoolean(KEY_IS_REDACTED, item.isRedacted());
            pb.putPersistableBundle(KEY_ITEM_PREFIX + i, itemPb);
        }
        return pb;
    }

    private static ScreenCaptureVideoPayload screenCaptureVideoFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        int size = pb.getInt(KEY_SIZE);
        List<ScreenCaptureItem> list = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            PersistableBundle itemPb = pb.getPersistableBundle(KEY_ITEM_PREFIX + i);
            list.add(
                    new ScreenCaptureItem.Builder()
                            .setPackageName(itemPb.getString(KEY_PACKAGE_NAME))
                            .setElementType(itemPb.getInt(KEY_TYPE))
                            .setRedacted(itemPb.getBoolean(KEY_IS_REDACTED))
                            .build());
        }
        return new ScreenCaptureVideoPayload.Builder()
                .setItems(list)
                .setEventType(pb.getInt(KEY_EVENT))
                .setSessionId(pb.getString(KEY_SESSION_ID))
                .build();
    }

    private static PersistableBundle enforcementToBundle(Enforcement enforcement) {
        PersistableBundle pb = new PersistableBundle();
        pb.putInt(KEY_VERDICT, enforcement.getVerdict());
        return pb;
    }

    private static Enforcement enforcementFromBundle(PersistableBundle pb) {
        if (pb == null) {
            return null;
        }
        return new Enforcement(pb.getInt(KEY_VERDICT));
    }
}
