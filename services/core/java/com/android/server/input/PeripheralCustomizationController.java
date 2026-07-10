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
package com.android.server.input;

import static com.android.hardware.input.Flags.enablePoemInputCustomizationImplV2;
import static com.android.hardware.input.Flags.supportPoemInputCustomization;

import android.annotation.Hide;
import android.annotation.MainThread;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.input.AidlAppAction;
import android.hardware.input.AidlCustomizationAction;
import android.hardware.input.AidlCustomizationTrigger;
import android.hardware.input.AidlPeripheralCustomizationData;
import android.hardware.input.AidlUriAction;
import android.hardware.input.AppCustomizationAction;
import android.hardware.input.ButtonCustomizationTrigger;
import android.hardware.input.CustomizationAction;
import android.hardware.input.CustomizationTrigger;
import android.hardware.input.InputDeviceIdentifier;
import android.hardware.input.InputManager;
import android.hardware.input.KeyCustomizationTrigger;
import android.hardware.input.SimpleCustomizationAction;
import android.hardware.input.UriCustomizationAction;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.UserHandle;
import android.os.UserManager;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Log;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.input.data.InputDataStore;
import com.android.server.input.data.PeripheralCustomizationPersistedData;
import com.android.server.input.data.PeripheralCustomizationRecord;
import com.android.server.uri.GrantUri;
import com.android.server.uri.UriGrantsManagerInternal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A component of {@link InputManagerService} responsible for managing peripheral input device
 * customizations.
 */
@Hide
// TODO(b/494449948): Add validation.
// TODO(b/494451824): Enforce vendor restrictions.
final class PeripheralCustomizationController implements InputManager.InputDeviceListener {
    private static final String TAG = "PeripheralCustomizationController";

    private static final int MSG_PERSIST_PERIPHERAL_CUSTOMIZATIONS = 1;
    private static final int MSG_LOAD_CURRENT_USER_PERIPHERAL_CUSTOMIZATIONS = 2;

    private static final int CLEAR_BUTTON_INTERCEPTION_MASK = 0;
    private static final int NOT_REMAPPABLE = -1;

    private final Object mUserLock = new Object();
    private final Handler mIoHandler;
    private final @NonNull Context mContext;
    private final @NonNull InputDeviceRemapper mInputDeviceRemapper;
    private final @NonNull InputDataStore mInputDataStore;
    private final @NonNull AllowedPeripheralAppsManager mAllowedAppsManager;
    private final @NonNull NativeInputManagerService mNative;
    private final @NonNull KeyGestureController mKeyGestureController;

    @UserIdInt
    @GuardedBy("mUserLock")
    private int mCurrentUserId = UserHandle.USER_SYSTEM;

    /**
     * A SparseArray where the index is the userId. Each entry is a Map containing
     * customization records for that user, keyed by a Pair of [VendorId, ProductId].
     * i.e. [UserId -> {Pair(VID, PID) -> PeripheralCustomizationRecord}].
     *
     * Getters must return a deep copy of the contained objects. While the data structure is
     * protected by a lock, the returned objects are not. Making a copy is crucial to prevent
     * concurrent modification issues and ensure thread safety.
     */
    @GuardedBy("mUserLock")
    private final SparseArray<Map<Pair<Integer, Integer>, PeripheralCustomizationRecord>>
            mPeripheralCustomizations = new SparseArray<>();

    private InputManager mInputManager;
    private UserManager mUserManager;
    private UriGrantsManagerInternal mUriGrantsManagerInternal;

    PeripheralCustomizationController(@NonNull Context context,
            @NonNull InputDeviceRemapper inputDeviceRemapper, @NonNull Looper ioLooper,
            @NonNull InputDataStore inputDataStore,
            @NonNull AllowedPeripheralAppsManager allowedAppsManager,
            @NonNull NativeInputManagerService nativeService,
            @NonNull KeyGestureController keyGestureController) {
        mContext = context;
        mInputDeviceRemapper = inputDeviceRemapper;
        mIoHandler = new Handler(ioLooper, this::handleIoMessage);
        mInputDataStore = inputDataStore;
        mAllowedAppsManager = allowedAppsManager;
        mNative = nativeService;
        mKeyGestureController = keyGestureController;
    }

    public void systemRunning() {
        mInputManager = Objects.requireNonNull(mContext.getSystemService(InputManager.class));
        mUserManager = Objects.requireNonNull(mContext.getSystemService(UserManager.class));
        mUriGrantsManagerInternal = Objects.requireNonNull(
                LocalServices.getService(UriGrantsManagerInternal.class));
        mInputManager.registerInputDeviceListener(this, mIoHandler);
        registerPackageUninstallBroadcastReceiver();
    }

    /**
     * Returns the {@link KeyEvent} key code associated with a given
     * {@code SimpleCustomizationAction}.
     *
     * @param action The {@code SimpleCustomizationAction.Type} to convert.
     * @return A valid {@code KeyEvent.KEYCODE_*} constant if the action can be remapped to a
     *         hardware key, {@link #NOT_REMAPPABLE} if the action is a software action that
     *         should not be remapped by the hardware layer, or {@link KeyEvent#KEYCODE_UNKNOWN}
     *         if the {@code SimpleCustomizationAction.Type} is not supported.
     */
    private static int getKeyCodeForActionType(@SimpleCustomizationAction.Type int action) {
        return switch (action) {
            case SimpleCustomizationAction.TYPE_BACK -> KeyEvent.KEYCODE_BACK;
            case SimpleCustomizationAction.TYPE_BRIGHTNESS_DOWN ->
                    KeyEvent.KEYCODE_BRIGHTNESS_DOWN;
            case SimpleCustomizationAction.TYPE_BRIGHTNESS_UP
                    -> KeyEvent.KEYCODE_BRIGHTNESS_UP;
            case SimpleCustomizationAction.TYPE_CALCULATOR
                    -> KeyEvent.KEYCODE_CALCULATOR;
            case SimpleCustomizationAction.TYPE_DICTATION -> KeyEvent.KEYCODE_DICTATE;
            case SimpleCustomizationAction.TYPE_EMOJI_MENU
                    -> KeyEvent.KEYCODE_EMOJI_PICKER;
            case SimpleCustomizationAction.TYPE_FORWARD -> KeyEvent.KEYCODE_FORWARD;
            case SimpleCustomizationAction.TYPE_LOCK -> KeyEvent.KEYCODE_LOCK;
            case SimpleCustomizationAction.TYPE_MEDIA_NEXT
                    -> KeyEvent.KEYCODE_MEDIA_NEXT;
            case SimpleCustomizationAction.TYPE_MEDIA_PLAY_PAUSE ->
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            case SimpleCustomizationAction.TYPE_MEDIA_PREVIOUS
                    -> KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            case SimpleCustomizationAction.TYPE_PRINT_SCREEN
                    -> KeyEvent.KEYCODE_SYSRQ;
            case SimpleCustomizationAction.TYPE_SCREEN_CAPTURE
                    -> KeyEvent.KEYCODE_SCREENSHOT;
            case SimpleCustomizationAction.TYPE_SHOW_DESKTOP -> KeyEvent.KEYCODE_HOME;
            case SimpleCustomizationAction.TYPE_VOLUME_DOWN
                    -> KeyEvent.KEYCODE_VOLUME_DOWN;
            case SimpleCustomizationAction.TYPE_VOLUME_MUTE
                    -> KeyEvent.KEYCODE_VOLUME_MUTE;
            case SimpleCustomizationAction.TYPE_VOLUME_UP
                    -> KeyEvent.KEYCODE_VOLUME_UP;
            case SimpleCustomizationAction.TYPE_ASSIST -> KeyEvent.KEYCODE_ASSIST;
            case SimpleCustomizationAction.TYPE_CONTEXTUAL_INSERT ->
                    KeyEvent.KEYCODE_CONTEXTUAL_INSERT;
            case SimpleCustomizationAction.TYPE_CONTEXTUAL_SEARCH ->
                    KeyEvent.KEYCODE_CONTEXTUAL_SEARCH;
            case SimpleCustomizationAction.TYPE_CONTEXTUAL_QUERY ->
                    KeyEvent.KEYCODE_CONTEXTUAL_QUERY;
            case SimpleCustomizationAction.TYPE_VOICE_ASSIST
                    -> KeyEvent.KEYCODE_VOICE_ASSIST;
            // Software-actions: Return NOT_REMAPPABLE to avoid hardware remapping
            case SimpleCustomizationAction.TYPE_DO_NOTHING,
                 SimpleCustomizationAction.TYPE_CLOSE_WINDOW,
                 SimpleCustomizationAction.TYPE_PARTIAL_SCREENSHOT -> NOT_REMAPPABLE;
            case SimpleCustomizationAction.TYPE_COPY ->
                    enablePoemInputCustomizationImplV2()
                            ? KeyEvent.KEYCODE_COPY : KeyEvent.KEYCODE_UNKNOWN;
            case SimpleCustomizationAction.TYPE_PASTE ->
                    enablePoemInputCustomizationImplV2()
                            ? KeyEvent.KEYCODE_PASTE : KeyEvent.KEYCODE_UNKNOWN;
            case SimpleCustomizationAction.TYPE_CUT ->
                    enablePoemInputCustomizationImplV2()
                            ? KeyEvent.KEYCODE_CUT : KeyEvent.KEYCODE_UNKNOWN;
            case SimpleCustomizationAction.TYPE_SWITCH_INPUT_LANGUAGE ->
                    enablePoemInputCustomizationImplV2()
                            ? KeyEvent.KEYCODE_LANGUAGE_SWITCH : KeyEvent.KEYCODE_UNKNOWN;
            default -> KeyEvent.KEYCODE_UNKNOWN;
        };
    }

    @MainThread
    public void setCurrentUserId(@UserIdInt int userId) {
        synchronized (mUserLock) {
            mCurrentUserId = userId;
        }
    }

    public void onUserUnlocked(@UserIdInt int userId) {
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                return;
            }
        }

        for (int deviceId : mInputManager.getInputDeviceIds()) {
            onInputDeviceAdded(deviceId);
        }
    }

    private int getCurrentUserId() {
        synchronized (mUserLock) {
            return mCurrentUserId;
        }
    }

    @NonNull
    private List<InputDevice> getDevices(int vendorId, int productId) {
        List<InputDevice> devices = new ArrayList<>();
        for (int deviceId : mInputManager.getInputDeviceIds()) {
            final InputDevice device = mInputManager.getInputDevice(deviceId);
            if (device != null && device.getVendorId() == vendorId
                    && device.getProductId() == productId) {
                devices.add(device);
            }
        }
        return devices;
    }

    @NonNull
    private List<InputDevice> validateAndGetDevices(int vendorId, int productId) {
        List<InputDevice> devices = getDevices(vendorId, productId);
        if (devices.isEmpty()) {
            throw new IllegalStateException(String.format(
                    "Device '%04x:%04x' is not connected",
                    vendorId,
                    productId));
        }
        return devices;
    }

    private String getCallingPackageName(int callingUid) {
        String packageName = mContext.getPackageManager().getNameForUid(callingUid);
        if (packageName == null) {
            throw new IllegalStateException("Could not resolve calling application name.");
        }
        return packageName;
    }

    private void enforceApprovedApp(int vendorId, int callingUid) {
        if (mAllowedAppsManager.isAppAllowed(vendorId, callingUid)) {
            return;
        }

        throw new SecurityException(TextUtils.formatSimple(
                "Calling UID %d is not approved for peripheral customizations on vendor %04x",
                callingUid, vendorId));
    }

    @NonNull
    private CustomizationTrigger createCustomizationTrigger(int vendorId, int productId,
            @NonNull AidlCustomizationTrigger aidlTrigger) {
        final int code = aidlTrigger.mCode;
        return switch (aidlTrigger.mType) {
            case CustomizationTrigger.TRIGGER_TYPE_KEY -> {
                if (!isKeyAllowedForCustomization(vendorId, productId, code)) {
                    throw new IllegalArgumentException(
                            KeyEvent.keyCodeToString(code) + " is not allowed for customization");
                }
                yield new KeyCustomizationTrigger(code);
            }
            case CustomizationTrigger.TRIGGER_TYPE_BUTTON -> {
                if (!isButtonAllowedForCustomization(vendorId, productId, code)) {
                    throw new IllegalArgumentException(
                            MotionEvent.buttonStateToString(code)
                                    + " is not allowed for customization");
                }
                yield new ButtonCustomizationTrigger(code);
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported trigger type: " + aidlTrigger.mType);
        };
    }

    private int getCustomizedButtonBitmask(@Nullable PeripheralCustomizationRecord record) {
        if (!supportPoemInputCustomization() || record == null
                || record.keyRemappingMap() == null) {
            return CLEAR_BUTTON_INTERCEPTION_MASK;
        }

        int bitmask = 0;
        for (CustomizationTrigger trigger : record.keyRemappingMap().keySet()) {
            if (trigger instanceof ButtonCustomizationTrigger) {
                bitmask |= trigger.getAidlTrigger().mCode;
            }
        }
        return bitmask;
    }

    public void addPeripheralCustomization(@UserIdInt int userId,
            AidlPeripheralCustomizationData data, int callingUid, int callingPid) {
        enforceApprovedApp(data.vendorId, callingUid);
        Objects.requireNonNull(data, "AidlPeripheralCustomizationData must not be null");
        Objects.requireNonNull(data.trigger, "trigger must not be null");
        Objects.requireNonNull(data.action, "action must not be null");

        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Persist customization once persistence is implemented.
                return;
            }
        }

        List<InputDevice> devices = validateAndGetDevices(data.vendorId, data.productId);
        CustomizationTrigger trigger = createCustomizationTrigger(
                data.vendorId, data.productId, data.trigger);
        // Capture the resolved package string for the calling UID. The raw calling UID is also
        // used. For tools sharing UIDs (android:sharedUserId), oemPackageName resolves arbitrarily
        // based on boot scan sequences. Storing the true calling UID enables deterministic profile
        // matching during background execution to eliminate package array ordering ambiguity.
        String callingPackageName = getCallingPackageName(callingUid);
        PeripheralCustomizationRecord dataToSave;
        CustomizationAction customizationAction;
        switch (data.action.getTag()) {
            case AidlCustomizationAction.simpleAction -> {
                customizationAction = new SimpleCustomizationAction(data.action
                        .getSimpleAction().actionType);
            }
            case AidlCustomizationAction.appAction -> {
                AidlAppAction aidlAppAction = data.action.getAppAction();
                if (callingPackageName.isEmpty()) {
                    throw new SecurityException("No packages associated with calling UID");
                }
                validateAppActionPermissions(userId, aidlAppAction, callingUid, callingPid);
                aidlAppAction.oemPackageName = callingPackageName;
                aidlAppAction.oemUid = callingUid;
                customizationAction = new AppCustomizationAction(aidlAppAction);
            }
            case AidlCustomizationAction.uriAction -> {
                AidlUriAction aidlUriAction = data.action.getUriAction();
                if (callingPackageName.isEmpty()) {
                    throw new SecurityException("No packages associated with calling UID");
                }
                validateUriPermissions(aidlUriAction.uri, callingUid, userId);
                aidlUriAction.oemPackageName = callingPackageName;
                aidlUriAction.oemUid = callingUid;
                customizationAction = new UriCustomizationAction(aidlUriAction);
            }
            default ->
                    throw new IllegalArgumentException("Unsupported action tag: "
                            + data.action.getTag());
        }

        dataToSave = createActionRecord(userId, data.vendorId, data.productId,
                trigger, customizationAction, callingPackageName);

        switch (trigger) {
            case KeyCustomizationTrigger keyTrigger -> {
                switch (customizationAction) {
                    case SimpleCustomizationAction simpleAction ->
                        applySimpleCustomizationActionRemapping(
                                userId, devices, keyTrigger, simpleAction);
                    case AppCustomizationAction appAction ->
                        registerPeripheralCustomization(userId, devices, keyTrigger, appAction);
                    case UriCustomizationAction uriAction ->
                        registerPeripheralCustomization(userId, devices, keyTrigger, uriAction);
                    default -> throw new IllegalArgumentException(
                            "Unsupported customization action type: "
                            + customizationAction.getClass().getSimpleName());
                }
            }
            case ButtonCustomizationTrigger buttonTrigger -> {
                int updatedButtonMask = getCustomizedButtonBitmask(dataToSave);
                for (InputDevice device : devices) {
                    mKeyGestureController.registerPeripheralCustomization(
                            userId, device.getId(), trigger, customizationAction);
                    mNative.requestPolicyInterceptionForButtons(device.getId(), updatedButtonMask);
                }
            }
            default -> throw new IllegalArgumentException("Unsupported trigger type: " + trigger);
        }

        mIoHandler.sendMessage(mIoHandler.obtainMessage(
                MSG_PERSIST_PERIPHERAL_CUSTOMIZATIONS, userId, 0, dataToSave));
    }

    private void applySimpleCustomizationActionRemapping(@UserIdInt int userId,
            List<InputDevice> devices, @NonNull KeyCustomizationTrigger trigger,
            @NonNull SimpleCustomizationAction action) {
        int keyCode = trigger.getKeyCode();
        int toKey = getKeyCodeForActionType(action.getType());
        for (InputDevice device : devices) {
            switch (toKey) {
                case NOT_REMAPPABLE -> {
                    mInputDeviceRemapper.removePeripheralKeyRemapping(
                            userId, device.getIdentifier(), keyCode);
                    mKeyGestureController.registerPeripheralCustomization(
                            userId, device.getId(), trigger, action);
                }
                case KeyEvent.KEYCODE_UNKNOWN ->
                        throw new IllegalArgumentException(
                                "Unsupported simple customization action type: "
                                        + action.getType());
                default ->
                        mInputDeviceRemapper.remapPeripheralKey(
                                userId, device.getIdentifier(), keyCode, toKey);
            }
        }
    }

    private void registerPeripheralCustomization(@UserIdInt int userId, List<InputDevice> devices,
            @NonNull CustomizationTrigger trigger, @NonNull CustomizationAction action) {
        for (InputDevice device : devices) {
            mKeyGestureController.registerPeripheralCustomization(
                     userId, device.getId(), trigger, action);
        }
    }

    private PeripheralCustomizationRecord createActionRecord(@UserIdInt int userId,
            int vendorId, int productId, @NonNull CustomizationTrigger trigger,
            @NonNull CustomizationAction action, @NonNull String packageName) {
        synchronized (mUserLock) {
            PeripheralCustomizationRecord pData = getOrCreateLocalCustomizationDataLocked(
                    userId, vendorId, productId, packageName);
            pData.keyRemappingMap().put(trigger, action);
            return new PeripheralCustomizationRecord(pData);
        }
    }

    private void validateUriPermissions(@Nullable Uri uri, int callingUid, int userId) {
        if (uri == null) {
            return;
        }

        String scheme = uri.getScheme();
        // Allowlist known-safe public web schemes (http/https) to bypass validation safely.
        if (IntentFilter.SCHEME_HTTP.equalsIgnoreCase(scheme)
                || IntentFilter.SCHEME_HTTPS.equalsIgnoreCase(scheme)) {
            return;
        }

        // Only content:// URIs can be validated by UriGrantsManagerInternal.
        // Block all other schemes (including file://) and throw a SecurityException.
        if (scheme == null || !ContentResolver.SCHEME_CONTENT.equalsIgnoreCase(scheme)) {
            throw new SecurityException("URI scheme is missing or unsupported: " + scheme);
        }
        GrantUri grantUri = GrantUri.resolve(
                userId, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (grantUri == null) {
            throw new IllegalArgumentException("Failed to resolve GrantUri for URI: " + uri);
        }

        boolean granted = mUriGrantsManagerInternal.checkUriPermission(
                grantUri,
                callingUid,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
                /* isFullAccessForContentUri */ true
        );

        if (!granted) {
            throw new SecurityException("Caller does not have permission to access URI: " + uri);
        }
    }

    private void validateAppActionPermissions(@UserIdInt int userId,
            @NonNull AidlAppAction aidlAppAction, int callingUid, int callingPid) {
        Objects.requireNonNull(aidlAppAction.action, "action must not be null");
        if (!android.content.Intent.ACTION_MAIN.equals(aidlAppAction.action)
                && !android.content.Intent.ACTION_VIEW.equals(aidlAppAction.action)) {
            throw new IllegalArgumentException("Only ACTION_MAIN or ACTION_VIEW are supported");
        }

        try {
            android.content.pm.ActivityInfo activityInfo =
                    mContext.createContextAsUser(UserHandle.of(userId), 0)
                            .getPackageManager()
                            .getActivityInfo(
                                    aidlAppAction.component,
                                    android.content.pm.PackageManager.ComponentInfoFlags.of(0));

            if (!activityInfo.exported && activityInfo.applicationInfo.uid != callingUid) {
                throw new SecurityException("Target component is not exported: "
                        + aidlAppAction.component);
            }

            if (activityInfo.permission != null) {
                int permission = mContext.checkPermission(
                        activityInfo.permission,
                        callingPid,
                        callingUid
                );
                if (permission != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    throw new SecurityException("Caller does not have required permission "
                            + activityInfo.permission + " to launch component "
                            + aidlAppAction.component);
                }
            }
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            throw new IllegalArgumentException("Target component not found: "
                    + aidlAppAction.component);
        }

        validateUriPermissions(aidlAppAction.data, callingUid, userId);
    }

    @GuardedBy("mUserLock")
    private PeripheralCustomizationRecord getOrCreateLocalCustomizationDataLocked(
            @UserIdInt int userId, int vendorId, int productId, String packageName) {

        Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                mPeripheralCustomizations.get(userId);
        if (userMap == null) {
            userMap = new ArrayMap<>();
            mPeripheralCustomizations.put(userId, userMap);
        }

        Pair<Integer, Integer> modelKey = new Pair<>(vendorId, productId);
        PeripheralCustomizationRecord record = userMap.get(modelKey);
        if (record == null) {
            record = new PeripheralCustomizationRecord(vendorId, productId, packageName,
                    new ArrayMap<>());
            userMap.put(modelKey, record);
        }
        return record;
    }

    public void removePeripheralCustomization(@UserIdInt int userId, int vendorId, int productId,
            @NonNull AidlCustomizationTrigger trigger, int callingUid) {
        enforceApprovedApp(vendorId, callingUid);
        List<InputDevice> devices = getDevices(vendorId, productId);

        CustomizationTrigger customizationTrigger = createCustomizationTrigger(
                vendorId, productId, trigger);

        PeripheralCustomizationRecord dataToSave = null;
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return;
            }
            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap != null) {
                Pair<Integer, Integer> modelKey = new Pair<>(vendorId, productId);
                PeripheralCustomizationRecord record = userMap.get(modelKey);
                if (record != null) {
                    record.keyRemappingMap().remove(customizationTrigger);

                    if (record.keyRemappingMap().isEmpty()) {
                        userMap.remove(modelKey);
                    }
                    dataToSave = new PeripheralCustomizationRecord(record);
                }

                if (userMap.isEmpty()) {
                    mPeripheralCustomizations.remove(userId);
                }
            }
        }

        switch (customizationTrigger) {
            case KeyCustomizationTrigger keyTrigger -> {
                for (InputDevice device : devices) {
                    mInputDeviceRemapper.removePeripheralKeyRemapping(
                            userId, device.getIdentifier(), keyTrigger.getKeyCode());
                }
            }
            case ButtonCustomizationTrigger buttonTrigger -> {
                int updatedButtonMask = getCustomizedButtonBitmask(dataToSave);
                for (InputDevice device : devices) {
                    mKeyGestureController.unregisterPeripheralCustomization(
                            userId, device.getId(), buttonTrigger);
                    mNative.requestPolicyInterceptionForButtons(device.getId(), updatedButtonMask);
                }
            }
            default -> throw new IllegalArgumentException("Unsupported trigger type: "
                    + customizationTrigger);
        }

        if (dataToSave != null) {
            mIoHandler.sendMessage(mIoHandler.obtainMessage(
                    MSG_PERSIST_PERIPHERAL_CUSTOMIZATIONS, userId, 0, dataToSave));
        }
    }

    private void removeAllPeripheralCustomizationsInternal(@UserIdInt int userId,
            int vendorId, int productId, @NonNull List<InputDevice> devices, int callingUid) {
        // TODO(b/514412228): Support empty file with no package name.
        PeripheralCustomizationRecord dataToSave =
                new PeripheralCustomizationRecord(
                        vendorId, productId, getCallingPackageName(callingUid), new ArrayMap<>());
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return;
            }
            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap != null) {
                userMap.remove(new Pair<>(vendorId, productId));
                if (userMap.isEmpty()) {
                    mPeripheralCustomizations.remove(userId);
                }
            }
        }

        for (InputDevice device : devices) {
            mInputDeviceRemapper.clearAllPeripheralKeyRemappings(userId, device.getIdentifier());
            mKeyGestureController.unregisterPeripheralCustomizations(userId, device.getId());
            mNative.requestPolicyInterceptionForButtons(device.getId(),
                    CLEAR_BUTTON_INTERCEPTION_MASK);
        }
        mIoHandler.sendMessage(mIoHandler.obtainMessage(
                MSG_PERSIST_PERIPHERAL_CUSTOMIZATIONS, userId, 0, dataToSave));
    }

    public void removeAllPeripheralCustomizations(@UserIdInt int userId, int vendorId,
            int productId, int callingUid) {
        enforceApprovedApp(vendorId, callingUid);
        List<InputDevice> devices = getDevices(vendorId, productId);
        removeAllPeripheralCustomizationsInternal(userId, vendorId, productId, devices, callingUid);
    }

    public boolean isKeyAllowedForCustomization(int vendorId, int productId,
            @KeyCustomizationTrigger.CustomizableKeyCode int keyCode) {
        List<InputDevice> devices = validateAndGetDevices(vendorId, productId);
        if (devices.isEmpty()) {
            return false;
        }
        if (!KeyCustomizationTrigger.isValidKeyCode(keyCode)) {
            return false;
        }
        return devicesHaveKey(devices, keyCode);
    }

    @Nullable
    public AidlPeripheralCustomizationData getPeripheralCustomization(@UserIdInt int userId,
            int vendorId, int productId, @NonNull AidlCustomizationTrigger trigger,
            int callingUid) {
        enforceApprovedApp(vendorId, callingUid);
        validateAndGetDevices(vendorId, productId);
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return null;
            }
            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap == null) {
                return null;
            }

            Pair<Integer, Integer> modelKey = new Pair<>(vendorId, productId);
            PeripheralCustomizationRecord record = userMap.get(modelKey);
            if (record == null) {
                return null;
            }

            CustomizationTrigger searchTrigger = createCustomizationTrigger(
                    vendorId, productId, trigger);
            CustomizationAction action = record.keyRemappingMap().get(searchTrigger);
            if (action == null) {
                return null;
            }

            AidlPeripheralCustomizationData data = new AidlPeripheralCustomizationData();
            data.vendorId = vendorId;
            data.productId = productId;
            data.trigger = trigger;
            data.action = toAidlCustomizationAction(action);
            return data;
        }
    }

    @NonNull
    public List<AidlPeripheralCustomizationData> getAllPeripheralCustomizations(
            @UserIdInt int userId, int vendorId, int productId, int callingUid) {
        enforceApprovedApp(vendorId, callingUid);
        validateAndGetDevices(vendorId, productId);
        List<AidlPeripheralCustomizationData> customizations = new ArrayList<>();

        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                // TODO(b/494449948): Support background user customizations once
                // persistence is implemented.
                return customizations;
            }

            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);
            if (userMap == null) {
                return customizations;
            }

            PeripheralCustomizationRecord record = userMap.get(new Pair<>(vendorId, productId));
            if (record == null || record.keyRemappingMap() == null) {
                return customizations;
            }

            for (Map.Entry<CustomizationTrigger, CustomizationAction> entry :
                    record.keyRemappingMap().entrySet()) {
                CustomizationAction action = entry.getValue();
                if (action == null) {
                    continue;
                }

                AidlPeripheralCustomizationData aidlData = new AidlPeripheralCustomizationData();
                aidlData.vendorId = vendorId;
                aidlData.productId = productId;
                aidlData.trigger = entry.getKey().getAidlTrigger();
                aidlData.action = toAidlCustomizationAction(action);

                if (aidlData.action != null) {
                    customizations.add(aidlData);
                }
            }
        }
        return customizations;
    }

    @Nullable
    private AidlCustomizationAction toAidlCustomizationAction(@NonNull CustomizationAction action) {
        return switch (action) {
            case SimpleCustomizationAction simpleAction ->
                    AidlCustomizationAction.simpleAction(simpleAction.getAidl());
            case AppCustomizationAction appAction ->
                    AidlCustomizationAction.appAction(appAction.getAidl());
            case UriCustomizationAction uca ->
                    AidlCustomizationAction.uriAction(uca.getAidl());
            default -> {
                throw new IllegalArgumentException("Unknown CustomizationAction type: "
                        + action.getClass().getName());
            }
        };
    }

    public boolean isButtonAllowedForCustomization(int vendorId, int productId,
            @ButtonCustomizationTrigger.CustomizableButton int buttonCode) {
        List<InputDevice> devices = validateAndGetDevices(vendorId, productId);
        if (devices.isEmpty()) {
            return false;
        }

        if (!ButtonCustomizationTrigger.isValidButtonCode(buttonCode)) {
            return false;
        }

        for (InputDevice device : devices) {
            if (device.supportsSource(InputDevice.SOURCE_MOUSE)
                    && (device.getSupportedButtons() & buttonCode) == buttonCode) {
                return true;
            }
        }
        return false;
    }

    private boolean devicesHaveKey(@NonNull List<InputDevice> devices, int keyCode) {
        for (int i = 0; i < devices.size(); i++) {
            InputDevice device = devices.get(i);
            if (device != null && device.hasKeys(keyCode)[0]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Loads peripheral customizations for the current user.
     *
     * @param userId The user ID that was current when this load operation was requested.
     * This is passed explicitly because this method is executed asynchronously
     * on the IO thread, and the current user may have changed between the time
     * the message was queued and when it is processed.
     */
    private void loadCustomizationsForCurrentUser(@UserIdInt int userId, int deviceId,
                                                  InputDeviceIdentifier identifier) {
        if (!supportPoemInputCustomization()) {
            return;
        }
        PeripheralCustomizationPersistedData persistedData =
                new PeripheralCustomizationPersistedData(identifier.getVendorId(),
                        identifier.getProductId());

        List<PeripheralCustomizationRecord> loadedData =
                mInputDataStore.loadData(userId, persistedData);
        if (loadedData == null || loadedData.isEmpty()) {
            return;
        }

        PeripheralCustomizationRecord record = loadedData.getFirst();
        if (record == null || record.keyRemappingMap() == null) {
            Slog.e(TAG, "Loaded null customization record or map for device: " + identifier);
            return;
        }

        Map<CustomizationTrigger, CustomizationAction> keyRemapping = record.keyRemappingMap();
        String packageName = loadedData.getFirst().packageName();
        synchronized (mUserLock) {
            if (userId != mCurrentUserId) {
                return;
            }

            PeripheralCustomizationRecord pData = getOrCreateLocalCustomizationDataLocked(
                    userId, identifier.getVendorId(), identifier.getProductId(), packageName);
            pData.keyRemappingMap().putAll(keyRemapping);
        }

        for (Map.Entry<CustomizationTrigger, CustomizationAction> entry : keyRemapping.entrySet()) {
            CustomizationTrigger trigger = entry.getKey();
            CustomizationAction action = entry.getValue();
            if (trigger == null || action == null) {
                Slog.w(TAG, "Skipping invalid customization entry (null trigger or action)");
                continue;
            }

            switch (trigger) {
                case KeyCustomizationTrigger keyTrigger -> {
                    int fromKey = keyTrigger.getKeyCode();
                    switch (action) {
                        case SimpleCustomizationAction simpleAction -> {
                            int toKey = getKeyCodeForActionType(simpleAction.getType());
                            if (toKey != KeyEvent.KEYCODE_UNKNOWN) {
                                mInputDeviceRemapper.remapPeripheralKey(
                                        userId, identifier, fromKey, toKey);
                            }
                        }
                        case AppCustomizationAction appAction ->
                            mKeyGestureController.registerPeripheralCustomization(
                                    userId, deviceId, keyTrigger, appAction);
                        case UriCustomizationAction uriAction ->
                            mKeyGestureController.registerPeripheralCustomization(
                                    userId, deviceId, keyTrigger, uriAction);
                        default ->
                            Slog.e(TAG, "Unexpected action type loaded from disk: "
                                    + action.getClass().getSimpleName());
                    }
                }
                case ButtonCustomizationTrigger buttonTrigger -> {
                    mKeyGestureController.registerPeripheralCustomization(
                            userId, deviceId, buttonTrigger, action);
                }
                default -> Slog.e(TAG, "Skipping unknown trigger during remapping: " + trigger);
            }
        }

        int buttonMask = getCustomizedButtonBitmask(record);
        if (buttonMask != 0) {
            mNative.requestPolicyInterceptionForButtons(deviceId, buttonMask);
        }
    }

    private boolean handleIoMessage(Message msg) {
        return switch (msg.what) {
            case MSG_PERSIST_PERIPHERAL_CUSTOMIZATIONS -> {
                if (msg.obj instanceof PeripheralCustomizationRecord data) {
                    int userId = msg.arg1;
                    PeripheralCustomizationPersistedData persistedData =
                            new PeripheralCustomizationPersistedData(
                                    data.vendorId(), data.productId());
                    mInputDataStore.saveData(userId, List.of(data), persistedData);
                }
                yield true;
            }
            case MSG_LOAD_CURRENT_USER_PERIPHERAL_CUSTOMIZATIONS -> {
                int userId = msg.arg1;
                int deviceId = msg.arg2;
                InputDeviceIdentifier identifier = (InputDeviceIdentifier) msg.obj;
                loadCustomizationsForCurrentUser(userId, deviceId, identifier);
                yield true;
            }
            default -> false;
        };
    }

    @Override
    public void onInputDeviceAdded(int deviceId) {
        if (!supportPoemInputCustomization()) {
            return;
        }
        InputDevice device = mInputManager.getInputDevice(deviceId);
        if (device == null) return;

        int currentUserId;
        synchronized (mUserLock) {
            currentUserId = mCurrentUserId;
        }

        if (!mUserManager.isUserUnlocked(currentUserId)) {
            return;
        }
        mIoHandler.obtainMessage(MSG_LOAD_CURRENT_USER_PERIPHERAL_CUSTOMIZATIONS,
                currentUserId, deviceId, device.getIdentifier()).sendToTarget();
    }

    @Override
    public void onInputDeviceRemoved(int deviceId) {
        // No action needed for device changes for now.
    }

    @Override
    public void onInputDeviceChanged(int deviceId) {
        // No action needed for device changes for now.
    }

    private void removeCustomizationsOnAppUninstall(@UserIdInt int userId,
                                                    @NonNull String packageName) {
        List<Pair<Integer, Integer>> modelKeysToRemove = new ArrayList<>();

        synchronized (mUserLock) {
            Map<Pair<Integer, Integer>, PeripheralCustomizationRecord> userMap =
                    mPeripheralCustomizations.get(userId);

            if (userMap == null || userMap.isEmpty()) {
                return;
            }

            for (PeripheralCustomizationRecord record : userMap.values()) {
                if (record != null && packageName.equals(record.packageName())) {
                    modelKeysToRemove.add(new Pair<>(record.vendorId(), record.productId()));
                }
            }

            if (modelKeysToRemove.isEmpty()) {
                return;
            }

            for (Pair<Integer, Integer> modelKey : modelKeysToRemove) {
                int vendorId = modelKey.first;
                int productId = modelKey.second;

                List<InputDevice> devices = getDevices(vendorId, productId);

                removeAllPeripheralCustomizationsInternal(userId, vendorId, productId, devices,
                        Binder.getCallingUid());
            }
        }
    }

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!Intent.ACTION_PACKAGE_REMOVED.equals(intent.getAction())) {
                return;
            }
            if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
                // This is an app update, not an uninstall.
                return;
            }
            if (intent.getData() == null) {
                return;
            }
            String packageName = intent.getData().getSchemeSpecificPart();
            if (packageName == null) {
                return;
            }
            final int uid = intent.getIntExtra(Intent.EXTRA_UID, -1);
            final int userId = UserHandle.getUserId(uid);
            Log.d(TAG, "Received ACTION_PACKAGE_REMOVED for package: " + packageName + " for user: "
                    + userId);
            removeCustomizationsOnAppUninstall(userId, packageName);
        }
    };

    private void registerPackageUninstallBroadcastReceiver() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        filter.addDataScheme("package");

        // Use registerReceiverAsUser if this is a system service to catch all user uninstalls
        mContext.registerReceiverAsUser(
                mReceiver, UserHandle.ALL, filter, null, BackgroundThread.getHandler());
    }

    public void addAllowedPeripheralApp(int vendorId, @NonNull String packageName,
            @NonNull byte[] certificateDigest) {
        mAllowedAppsManager.addAllowedPeripheralApp(vendorId, packageName,
                certificateDigest);
    }

    public void removeAllowedPeripheralApp(int vendorId, @NonNull String packageName) {
        mAllowedAppsManager.removeAllowedPeripheralApp(vendorId, packageName);
    }
}
