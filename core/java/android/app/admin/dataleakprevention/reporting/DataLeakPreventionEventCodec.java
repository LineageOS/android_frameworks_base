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
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Coder/Decoder for DataLeakPreventionEvent using compact JSON format. */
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

    private static final String KEY_PACKAGE_NAME = "pkg";
    private static final String KEY_SIZE = "size";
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
    private static final String KEY_ITEMS = "items";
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

    /**
     * Encodes the DLP event into a compact JSON string for storage.
     *
     * @param event The data leak prevention event to encode.
     * @return The serialized string representation.
     * @throws IllegalArgumentException if the event fails to encode.
     */
    public static @NonNull String encode(@NonNull DataLeakPreventionEvent event) {
        try {
            JSONObject json = new JSONObject();
            json.put(KEY_TIMESTAMP_MILLIS, event.getTimestamp().toEpochMilli());
            json.put(KEY_USER_ID, event.getUserId());
            if (event.getRuleId() != null) {
                json.put(KEY_RULE_ID, event.getRuleId());
            }
            if (event.getTransferAction() != null) {
                json.put(KEY_TRANSFER_ACTION, event.getTransferAction().getActionType());
            }
            if (event.getSource() != null) {
                json.put(KEY_SOURCE, sourceToJson(event.getSource()));
            }
            if (event.getDestination() != null) {
                json.put(KEY_DESTINATION, destToJson(event.getDestination()));
            }
            if (event.getPayload() != null) {
                json.put(KEY_PAYLOAD, payloadToJson(event.getPayload()));
            }
            if (event.getEnforcement() != null) {
                json.put(KEY_ENFORCEMENT, enforcementToJson(event.getEnforcement()));
            }
            return json.toString();
        } catch (JSONException e) {
            throw new IllegalArgumentException("Failed to encode DataLeakPreventionEvent", e);
        }
    }

    /**
     * Decodes a stored JSON string back into a DLP event.
     *
     * @param serialized The serialized string representation.
     * @return The decoded DataLeakPreventionEvent.
     * @throws IllegalArgumentException if the event fails to decode.
     */
    public static @NonNull DataLeakPreventionEvent decode(@NonNull String serialized) {
        try {
            JSONObject json = new JSONObject(serialized);
            long timestamp = json.getLong(KEY_TIMESTAMP_MILLIS);
            int userId = json.getInt(KEY_USER_ID);
            String ruleId = json.has(KEY_RULE_ID) ? json.getString(KEY_RULE_ID) : null;
            int actionType = json.optInt(KEY_TRANSFER_ACTION);
            Source source =
                    json.has(KEY_SOURCE) ? sourceFromJson(json.getJSONObject(KEY_SOURCE)) : null;
            TransferAction action = new TransferAction(actionType);
            Destination dest =
                    json.has(KEY_DESTINATION)
                            ? destFromJson(json.getJSONObject(KEY_DESTINATION))
                            : null;
            Payload payload =
                    json.has(KEY_PAYLOAD) ? payloadFromJson(json.getJSONObject(KEY_PAYLOAD)) : null;
            Enforcement enforcement =
                    json.has(KEY_ENFORCEMENT)
                            ? enforcementFromJson(json.getJSONObject(KEY_ENFORCEMENT))
                            : null;

            return new DataLeakPreventionEvent.Builder()
                    .setTimestamp(Instant.ofEpochMilli(timestamp))
                    .setUserId(userId)
                    .setRuleId(ruleId)
                    .setSource(source)
                    .setTransferAction(action)
                    .setDestination(dest)
                    .setPayload(payload)
                    .setEnforcement(enforcement)
                    .build();
        } catch (JSONException e) {
            throw new IllegalArgumentException("Failed to decode DataLeakPreventionEvent", e);
        }
    }

    // --- JSON Mapping Helpers ---

    private static JSONObject sourceToJson(Source source) throws JSONException {
        JSONObject json = new JSONObject();
        if (source instanceof AppSource) {
            json.put(KEY_TYPE, SOURCE_TYPE_APP);
            JSONArray arr = new JSONArray();
            for (AppEntity app : ((AppSource) source).getAppEntities()) {
                JSONObject appJson = new JSONObject();
                appJson.put(KEY_PACKAGE_NAME, app.getPackageName());
                arr.put(appJson);
            }
            json.put(KEY_APP, arr);
        }
        return json;
    }

    private static Source sourceFromJson(JSONObject json) throws JSONException {
        int type = json.getInt(KEY_TYPE);
        if (type == SOURCE_TYPE_APP) {
            JSONArray arr = json.getJSONArray(KEY_APP);
            List<AppEntity> list = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject appJson = arr.getJSONObject(i);
                list.add(new AppEntity(appJson.getString(KEY_PACKAGE_NAME)));
            }
            return new AppSource(list);
        } else {
            throw new IllegalArgumentException("Unknown source type: " + type);
        }
    }

    private static JSONObject destToJson(Destination dest) throws JSONException {
        JSONObject json = new JSONObject();
        json.put(KEY_USER_AFFILIATED_STATE, dest.getUserAffiliatedState());
        if (dest instanceof AppDestination) {
            json.put(KEY_TYPE, DESTINATION_TYPE_APP);
            JSONObject appJson = new JSONObject();
            appJson.put(KEY_PACKAGE_NAME, ((AppDestination) dest).getAppEntity().getPackageName());
            json.put(KEY_APP, appJson);
        } else if (dest instanceof StorageDestination) {
            json.put(KEY_TYPE, DESTINATION_TYPE_STORAGE);
            StorageEntity storage = ((StorageDestination) dest).getStorageEntity();
            JSONObject stJson = new JSONObject();
            stJson.put(KEY_TYPE, storage.getStorageType());
            if (storage.getUri() != null) stJson.put(KEY_URI, storage.getUri().toString());
            if (storage.getVendorId() != null) stJson.put(KEY_VENDOR_ID, storage.getVendorId());
            if (storage.getProductId() != null) stJson.put(KEY_PRODUCT_ID, storage.getProductId());
            json.put(KEY_STORAGE, stJson);
        }
        return json;
    }

    private static Destination destFromJson(JSONObject json) throws JSONException {
        int level = json.getInt(KEY_USER_AFFILIATED_STATE);
        int type = json.getInt(KEY_TYPE);
        if (type == DESTINATION_TYPE_APP) {
            JSONObject appJson = json.getJSONObject(KEY_APP);
            return new AppDestination(new AppEntity(appJson.getString(KEY_PACKAGE_NAME)), level);
        } else if (type == DESTINATION_TYPE_STORAGE) {
            JSONObject stJson = json.getJSONObject(KEY_STORAGE);
            String uriStr = stJson.optString(KEY_URI, null);
            return new StorageDestination(
                    new StorageEntity.Builder(stJson.getInt(KEY_TYPE))
                            .setUri(
                                    uriStr == null || uriStr.isEmpty()
                                            ? null
                                            : android.net.Uri.parse(uriStr))
                            .setVendorId(stJson.optString(KEY_VENDOR_ID, null))
                            .setProductId(stJson.optString(KEY_PRODUCT_ID, null))
                            .build(),
                    level);
        } else {
            throw new IllegalArgumentException("Unknown destination type: " + type);
        }
    }

    private static JSONObject payloadToJson(Payload payload) throws JSONException {
        JSONObject json = new JSONObject();
        if (payload instanceof DataTransferPayload) {
            json.put(KEY_TYPE, PAYLOAD_TYPE_DATA_TRANSFER);
            JSONArray arr = new JSONArray();
            for (DataTransferItem item : ((DataTransferPayload) payload).getItems()) {
                JSONObject itemJson = new JSONObject();
                if (item instanceof PlainTextItem) {
                    itemJson.put(KEY_TYPE, ITEM_TYPE_PLAIN_TEXT);
                    PlainTextItem p = (PlainTextItem) item;
                    JSONObject dataJson = new JSONObject();
                    dataJson.put(KEY_SIZE, p.getSizeBytes());
                    if (p.getSha256Hash() != null) {
                        dataJson.put(
                                KEY_SHA256_HASH,
                                android.util.Base64.encodeToString(
                                        p.getSha256Hash(), android.util.Base64.NO_WRAP));
                    }
                    dataJson.put(KEY_IS_SENSITIVE, p.isSensitive());
                    itemJson.put(KEY_DATA, dataJson);
                } else if (item instanceof FileItem) {
                    itemJson.put(KEY_TYPE, ITEM_TYPE_FILE);
                    FileItem f = (FileItem) item;
                    JSONObject dataJson = new JSONObject();
                    if (f.getMimeType() != null) dataJson.put(KEY_MIME, f.getMimeType());
                    dataJson.put(KEY_SIZE, f.getSizeBytes());
                    if (f.getSha256Hash() != null) {
                        dataJson.put(
                                KEY_SHA256_HASH,
                                android.util.Base64.encodeToString(
                                        f.getSha256Hash(), android.util.Base64.NO_WRAP));
                    }
                    if (f.getUri() != null) dataJson.put(KEY_URI, f.getUri().toString());
                    itemJson.put(KEY_DATA, dataJson);
                }
                arr.put(itemJson);
            }
            json.put(KEY_DATA_TRANSFER_PAYLOAD, arr);
        } else if (payload instanceof ScreenCaptureImagePayload) {
            json.put(KEY_TYPE, PAYLOAD_TYPE_SCREEN_CAPTURE_IMAGE);
            JSONArray arr = new JSONArray();
            for (ScreenCaptureItem item : ((ScreenCaptureImagePayload) payload).getItems()) {
                JSONObject itemJson = new JSONObject();
                itemJson.put(KEY_PACKAGE_NAME, item.getPackageName());
                itemJson.put(KEY_TYPE, item.getElementType());
                itemJson.put(KEY_IS_REDACTED, item.isRedacted());
                arr.put(itemJson);
            }
            json.put(KEY_SCREEN_CAPTURE_PAYLOAD, arr);
        } else if (payload instanceof ScreenCaptureVideoPayload) {
            json.put(KEY_TYPE, PAYLOAD_TYPE_SCREEN_CAPTURE_VIDEO);
            JSONObject scJson = new JSONObject();
            scJson.put(KEY_EVENT, ((ScreenCaptureVideoPayload) payload).getEventType());
            if (((ScreenCaptureVideoPayload) payload).getSessionId() != null) {
                scJson.put(KEY_SESSION_ID, ((ScreenCaptureVideoPayload) payload).getSessionId());
            }
            JSONArray arr = new JSONArray();
            for (ScreenCaptureItem item : ((ScreenCaptureVideoPayload) payload).getItems()) {
                JSONObject itemJson = new JSONObject();
                itemJson.put(KEY_PACKAGE_NAME, item.getPackageName());
                itemJson.put(KEY_TYPE, item.getElementType());
                itemJson.put(KEY_IS_REDACTED, item.isRedacted());
                arr.put(itemJson);
            }
            scJson.put(KEY_ITEMS, arr);
            json.put(KEY_SCREEN_CAPTURE_PAYLOAD, scJson);
        }
        return json;
    }

    private static Payload payloadFromJson(JSONObject json) throws JSONException {
        int type = json.getInt(KEY_TYPE);
        if (type == PAYLOAD_TYPE_DATA_TRANSFER) {
            JSONArray arr = json.getJSONArray(KEY_DATA_TRANSFER_PAYLOAD);
            List<DataTransferItem> list = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject itemJson = arr.getJSONObject(i);
                int itemType = itemJson.getInt(KEY_TYPE);
                JSONObject dataJson = itemJson.getJSONObject(KEY_DATA);
                if (itemType == ITEM_TYPE_PLAIN_TEXT) {
                    String hashStr = dataJson.optString(KEY_SHA256_HASH, null);
                    list.add(
                            new PlainTextItem.Builder()
                                    .setSizeBytes(dataJson.getLong(KEY_SIZE))
                                    .setSha256Hash(
                                            hashStr == null
                                                    ? null
                                                    : android.util.Base64.decode(
                                                            hashStr, android.util.Base64.NO_WRAP))
                                    .setSensitive(dataJson.getBoolean(KEY_IS_SENSITIVE))
                                    .build());
                } else if (itemType == ITEM_TYPE_FILE) {
                    String hashStr = dataJson.optString(KEY_SHA256_HASH, null);
                    String uriStr = dataJson.optString(KEY_URI, null);
                    list.add(
                            new FileItem.Builder()
                                    .setMimeType(dataJson.optString(KEY_MIME, null))
                                    .setSizeBytes(dataJson.getLong(KEY_SIZE))
                                    .setSha256Hash(
                                            hashStr == null
                                                    ? null
                                                    : android.util.Base64.decode(
                                                            hashStr, android.util.Base64.NO_WRAP))
                                    .setUri(
                                            uriStr == null || uriStr.isEmpty()
                                                    ? null
                                                    : android.net.Uri.parse(uriStr))
                                    .build());
                }
            }
            return new DataTransferPayload(list);
        } else if (type == PAYLOAD_TYPE_SCREEN_CAPTURE_IMAGE) {
            JSONArray arr = json.getJSONArray(KEY_SCREEN_CAPTURE_PAYLOAD);
            List<ScreenCaptureItem> list = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject itemJson = arr.getJSONObject(i);
                list.add(
                        new ScreenCaptureItem.Builder()
                                .setPackageName(itemJson.getString(KEY_PACKAGE_NAME))
                                .setElementType(itemJson.getInt(KEY_TYPE))
                                .setRedacted(itemJson.getBoolean(KEY_IS_REDACTED))
                                .build());
            }
            return new ScreenCaptureImagePayload.Builder().setItems(list).build();
        } else if (type == PAYLOAD_TYPE_SCREEN_CAPTURE_VIDEO) {
            JSONObject scJson = json.getJSONObject(KEY_SCREEN_CAPTURE_PAYLOAD);
            int eventType = scJson.getInt(KEY_EVENT);
            String sessionId = scJson.optString(KEY_SESSION_ID, null);
            JSONArray arr = scJson.getJSONArray(KEY_ITEMS);
            List<ScreenCaptureItem> list = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                JSONObject itemJson = arr.getJSONObject(i);
                list.add(
                        new ScreenCaptureItem.Builder()
                                .setPackageName(itemJson.getString(KEY_PACKAGE_NAME))
                                .setElementType(itemJson.getInt(KEY_TYPE))
                                .setRedacted(itemJson.getBoolean(KEY_IS_REDACTED))
                                .build());
            }
            return new ScreenCaptureVideoPayload.Builder()
                    .setItems(list)
                    .setEventType(eventType)
                    .setSessionId(sessionId)
                    .build();
        } else {
            throw new IllegalArgumentException("Unknown payload type: " + type);
        }
    }

    private static JSONObject enforcementToJson(Enforcement enforcement) throws JSONException {
        JSONObject json = new JSONObject();
        json.put(KEY_VERDICT, enforcement.getVerdict());
        return json;
    }

    private static Enforcement enforcementFromJson(JSONObject json) throws JSONException {
        return new Enforcement(json.getInt(KEY_VERDICT));
    }
}
