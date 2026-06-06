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

package com.android.server.input.data;

import static com.android.internal.util.Preconditions.checkArgument;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.content.ComponentName;
import android.hardware.input.AidlAppAction;
import android.hardware.input.AidlUriAction;
import android.hardware.input.AppCustomizationAction;
import android.hardware.input.ButtonCustomizationTrigger;
import android.hardware.input.CustomizationAction;
import android.hardware.input.CustomizationTrigger;
import android.hardware.input.KeyCustomizationTrigger;
import android.hardware.input.SimpleCustomizationAction;
import android.hardware.input.UriCustomizationAction;
import android.net.Uri;
import android.util.ArrayMap;
import android.util.Slog;

import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * {@link PersistedData} implementation for PeripheralCustomizationRecord,
 * designed to be used with device-specific XML files.
 */
@Hide
public final class PeripheralCustomizationPersistedData
        extends PersistedData<PeripheralCustomizationRecord> {

    private static final String TAG = "PeripheralCustomizationPersistedData";

    /** Root tag for a single device's customization in its own file. */
    private static final String TAG_ROOT = "peripheral-device-customizations";
    private static final String TAG_VERSION = "version";
    private static final String TAG_PERIPHERAL = "peripheral";
    private static final String TAG_CUSTOMIZATION = "customization";
    private static final String TAG_KEY_TRIGGER = "key-trigger";
    private static final String TAG_APP_ACTION = "app-action";
    private static final String TAG_BUTTON_TRIGGER = "button-trigger";
    private static final String TAG_SIMPLE_ACTION = "simple-action";
    private static final String TAG_URI_ACTION = "uri-action";

    private static final String ATTR_VENDOR_ID = "vendorId";
    private static final String ATTR_PRODUCT_ID = "productId";
    private static final String ATTR_PACKAGE_NAME = "packageName";
    private static final String ATTR_BUTTON = "button";
    private static final String ATTR_KEYCODE = "keycode";
    private static final String ATTR_TYPE = "type";
    private static final String ATTR_COMPONENT = "component";
    private static final String ATTR_ACTION = "action";
    private static final String ATTR_DATA = "data";
    private static final String ATTR_OEM_PACKAGE = "oemPackage";
    private static final String ATTR_OEM_UID = "oemUid";
    private static final String ATTR_URI = "uri";

    private static final int CURRENT_VERSION = 1;

    public PeripheralCustomizationPersistedData(int vendorId, int productId) {
        super(String.format("vendor_%04x_product_%04x_peripheral_customization",
                vendorId, productId));
    }

    @Override
    @NonNull
    public List<PeripheralCustomizationRecord> readListFromXml(@NonNull TypedXmlPullParser parser)
            throws XmlPullParserException, IOException {
        List<PeripheralCustomizationRecord> result = new ArrayList<>();

        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT) {
            if (type != XmlPullParser.START_TAG) {
                continue;
            }

            switch (parser.getName()) {
                case TAG_PERIPHERAL -> {
                    int vendorId = parser.getAttributeInt(null, ATTR_VENDOR_ID);
                    int productId = parser.getAttributeInt(null, ATTR_PRODUCT_ID);
                    String packageName = parser.getAttributeValue(null, ATTR_PACKAGE_NAME);

                    Map<CustomizationTrigger, CustomizationAction> remappingMap =
                            readPeripheralRecord(parser);
                    result.add(new PeripheralCustomizationRecord(vendorId, productId,
                            packageName, remappingMap));
                }
            }
        }

        return result;
    }

    private static Map<CustomizationTrigger, CustomizationAction> readPeripheralRecord(
            TypedXmlPullParser parser) throws XmlPullParserException, IOException {
        Map<CustomizationTrigger, CustomizationAction> remappingMap = new ArrayMap<>();
        final int outerDepth = parser.getDepth();
        int type;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > outerDepth)) {
            if (type != XmlPullParser.START_TAG) {
                continue;
            }

            if (TAG_CUSTOMIZATION.equals(parser.getName())) {
                readCustomization(parser, remappingMap);
            }
        }
        return remappingMap;
    }

    private static void readCustomization(TypedXmlPullParser parser,
            Map<CustomizationTrigger, CustomizationAction> remappingMap)
            throws XmlPullParserException, IOException {
        final int outerDepth = parser.getDepth();
        int type;
        CustomizationTrigger trigger = null;
        CustomizationAction action = null;
        while ((type = parser.next()) != XmlPullParser.END_DOCUMENT
                && (type != XmlPullParser.END_TAG || parser.getDepth() > outerDepth)) {
            if (type != XmlPullParser.START_TAG) {
                continue;
            }

            switch (parser.getName()) {
                case TAG_KEY_TRIGGER -> {
                    if (trigger != null) {
                        throw new XmlPullParserException(
                                "Found multiple triggers in a single customization block.");
                    }
                    int keycode = parser.getAttributeInt(null, ATTR_KEYCODE);
                    trigger = new KeyCustomizationTrigger(keycode);
                }
                case TAG_BUTTON_TRIGGER -> {
                    if (trigger != null) {
                        throw new XmlPullParserException(
                                "Found multiple triggers in a single customization block.");
                    }
                    int buttonCode = parser.getAttributeInt(null, ATTR_BUTTON);
                    trigger = new ButtonCustomizationTrigger(buttonCode);
                }
                case TAG_SIMPLE_ACTION -> {
                    if (action != null) {
                        throw new XmlPullParserException(
                                "Found multiple actions in a single customization block.");
                    }
                    int actionType = parser.getAttributeInt(null, ATTR_TYPE);
                    action = new SimpleCustomizationAction(actionType);
                }
                case TAG_APP_ACTION -> {
                    if (action != null) {
                        throw new XmlPullParserException(
                                "Found multiple actions in a single customization block.");
                    }
                    String componentStr = parser.getAttributeValue(null, ATTR_COMPONENT);
                    ComponentName component = ComponentName.unflattenFromString(componentStr);
                    if (component == null) {
                        throw new XmlPullParserException(
                                "Failed to parse ComponentName from string: " + componentStr);
                    }
                    String actionStr = parser.getAttributeValue(null, ATTR_ACTION);
                    String dataStr = parser.getAttributeValue(null, ATTR_DATA);
                    Uri data = dataStr != null ? Uri.parse(dataStr) : null;
                    String oemPackage = parser.getAttributeValue(null, ATTR_OEM_PACKAGE);
                    int oemUid = parser.getAttributeInt(null, ATTR_OEM_UID, -1);

                    AidlAppAction aidlAppAction = new AidlAppAction();
                    aidlAppAction.component = component;
                    aidlAppAction.action = actionStr;
                    aidlAppAction.data = data;
                    aidlAppAction.oemPackageName = oemPackage;
                    aidlAppAction.oemUid = oemUid;

                    action = new AppCustomizationAction(aidlAppAction);
                }
                case TAG_URI_ACTION -> {
                    if (action != null) {
                        throw new XmlPullParserException(
                                "Found multiple actions in a single customization block.");
                    }
                    int actionType = parser.getAttributeInt(null, ATTR_TYPE);
                    String uriStr = parser.getAttributeValue(null, ATTR_URI);
                    if (uriStr == null) {
                        throw new XmlPullParserException(
                                "UriCustomizationAction missing required '" + ATTR_URI
                                + "' attribute");
                    }
                    Uri uri = Uri.parse(uriStr);
                    String oemPackage = parser.getAttributeValue(null, ATTR_OEM_PACKAGE);
                    int oemUid = parser.getAttributeInt(null, ATTR_OEM_UID, -1);

                    AidlUriAction aidlAction = new AidlUriAction();
                    aidlAction.actionType = actionType;
                    aidlAction.uri = uri;
                    aidlAction.oemPackageName = oemPackage;
                    aidlAction.oemUid = oemUid;

                    action = new UriCustomizationAction(aidlAction);
                }
            }
        }

        if (trigger != null && action != null) {
            remappingMap.put(trigger, action);
        } else {
            Slog.w(TAG, "Incomplete customization mapping found. trigger=" + trigger
                    + ", action=" + action);
        }
    }

    @Override
    public void writeListToXml(@NonNull TypedXmlSerializer serializer,
            @NonNull List<PeripheralCustomizationRecord> customizationDataList) throws IOException {
        serializer.startDocument(null, true);
        if (customizationDataList.isEmpty()) {
            serializer.endDocument();
            return;
        }

        if (customizationDataList.size() > 1) {
            Slog.wtf(TAG, "Expected at most one PeripheralCustomizationRecord item "
                    + "for a device-specific file");
        }

        serializer.startTag(null, TAG_ROOT);
        serializer.startTag(null, TAG_VERSION);
        serializer.text(String.valueOf(CURRENT_VERSION));
        serializer.endTag(null, TAG_VERSION);

        writeDeviceCustomizationToXml(serializer, customizationDataList);
        serializer.endTag(null, TAG_ROOT);
        serializer.endDocument();
    }

    private static void writeDeviceCustomizationToXml(TypedXmlSerializer serializer,
             List<PeripheralCustomizationRecord> dataList) throws IOException {
        for (PeripheralCustomizationRecord data : dataList) {
            serializer.startTag(null, TAG_PERIPHERAL);
            serializer.attributeInt(null, ATTR_VENDOR_ID, data.vendorId());
            serializer.attributeInt(null, ATTR_PRODUCT_ID, data.productId());
            serializer.attribute(null, ATTR_PACKAGE_NAME, data.packageName());

            if (data.keyRemappingMap() != null) {
                for (Map.Entry<CustomizationTrigger, CustomizationAction> entry :
                        data.keyRemappingMap().entrySet()) {
                    serializer.startTag(null, TAG_CUSTOMIZATION);

                    CustomizationTrigger trigger = entry.getKey();
                    switch (trigger) {
                        case KeyCustomizationTrigger keyTrigger -> {
                            serializer.startTag(null, TAG_KEY_TRIGGER);
                            serializer.attributeInt(null, ATTR_KEYCODE,
                                    keyTrigger.getKeyCode());
                            serializer.endTag(null, TAG_KEY_TRIGGER);
                        }
                        case ButtonCustomizationTrigger buttonTrigger -> {
                            serializer.startTag(null, TAG_BUTTON_TRIGGER);
                            serializer.attributeInt(null, ATTR_BUTTON,
                                    buttonTrigger.getButtonCode());
                            serializer.endTag(null, TAG_BUTTON_TRIGGER);
                        }
                        default -> throw new IllegalArgumentException(
                                "Unexpected trigger type: " + trigger.getClass().getName());
                    }

                    CustomizationAction action = entry.getValue();
                    switch (action) {
                        case SimpleCustomizationAction sca -> {
                            serializer.startTag(null, TAG_SIMPLE_ACTION);
                            serializer.attributeInt(null, ATTR_TYPE,
                                    sca.getType());
                            serializer.endTag(null, TAG_SIMPLE_ACTION);
                        }
                        case AppCustomizationAction aca -> {
                            serializer.startTag(null, TAG_APP_ACTION);
                            AidlAppAction aidlAppAction = aca.getAidl();
                            serializer.attribute(null, ATTR_COMPONENT,
                                    aidlAppAction.component.flattenToString());
                            if (aidlAppAction.action != null) {
                                serializer.attribute(null, ATTR_ACTION, aidlAppAction.action);
                            }
                            if (aidlAppAction.data != null) {
                                serializer.attribute(null, ATTR_DATA,
                                        aidlAppAction.data.toString());
                            }
                            if (aidlAppAction.oemPackageName != null) {
                                serializer.attribute(null, ATTR_OEM_PACKAGE,
                                        aidlAppAction.oemPackageName);
                            }
                            serializer.attributeInt(null, ATTR_OEM_UID, aidlAppAction.oemUid);
                            serializer.endTag(null, TAG_APP_ACTION);
                        }
                        case UriCustomizationAction uca -> {
                            AidlUriAction aidlAction = uca.getAidl();
                            checkArgument(aidlAction.uri != null,
                                    "UriCustomizationAction must have a non-null URI "
                                        + "to be persisted.");

                            serializer.startTag(null, TAG_URI_ACTION);
                            serializer.attributeInt(null, ATTR_TYPE, aidlAction.actionType);
                            serializer.attribute(null, ATTR_URI, aidlAction.uri.toString());

                            if (aidlAction.oemPackageName != null) {
                                serializer.attribute(null, ATTR_OEM_PACKAGE,
                                        aidlAction.oemPackageName);
                            }
                            serializer.attributeInt(null, ATTR_OEM_UID, aidlAction.oemUid);
                            serializer.endTag(null, TAG_URI_ACTION);
                        }
                        default -> throw new IllegalArgumentException(
                                "Unexpected action type: " + action.getClass().getSimpleName());
                    }

                    serializer.endTag(null, TAG_CUSTOMIZATION);
                }
            }
            serializer.endTag(null, TAG_PERIPHERAL);
        }
    }

    @Override
    public StorageType getStorageType() {
        return StorageType.CREDENTIAL_ENCRYPTED;
    }
}
