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

package com.android.server.security.authenticationpolicy.agent;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.app.role.RoleManager;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.companion.AssociationInfo;
import android.companion.DeviceId;
import android.content.pm.Signature;
import android.content.pm.SigningDetails;
import android.os.RemoteException;
import android.os.UserHandle;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage.CallingPackage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.AuthenticationPolicyManager;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.security.authenticationpolicy.extensions.ComputerControlSourceDeviceInfo;
import android.util.ArraySet;
import android.util.Slog;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.CallingPackageProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.ComputerControlExtensionProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.DeviceLockStateProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.DeviceTypeProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.ProtectedServiceExtensionsProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.UserIdProto;
import com.android.server.security.authenticationpolicy.agent.extensions.ProtectedServiceExtensions;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/**
 * Stateless payload parser for serializing and deserializing cross-device authentication
 * messages. Acts as an instantiable wrapper to collect full device state.
 */
@Hide
public class CrossDeviceAuthenticatedMessageParser {
    private static final String TAG = "CrossDeviceAuthenticatedMessageParser";

    @FunctionalInterface
    public interface RoleSupplier {
        /** Returns list of package names holding the role for the given user. */
        @Nullable
        List<String> getRoleHolders(@NonNull String role, @NonNull UserHandle userHandle);
    }

    private final PackageManager mPackageManager;
    private final KeyguardManager mKeyguardManager;
    private final RoleSupplier mRoleSupplier;
    private final Clock mClock;

    public CrossDeviceAuthenticatedMessageParser(
            @NonNull PackageManager packageManager,
            @NonNull KeyguardManager keyguardManager,
            @NonNull RoleSupplier roleSupplier,
            @NonNull Clock clock) {
        mPackageManager = Objects.requireNonNull(packageManager);
        mKeyguardManager = Objects.requireNonNull(keyguardManager);
        mRoleSupplier = Objects.requireNonNull(roleSupplier);
        mClock = Objects.requireNonNull(clock);
    }

    /**
     * Constructs the full proto payload from injected system state, calling package, and
     * evaluated protected service extensions.
     */
    public byte[] serializeDeviceState(
            @NonNull UUID uuid,
            @NonNull UserHandle userId,
            @NonNull String requestingPackageName,
            @NonNull AssociationInfo associationInfo,
            @NonNull List<ProtectedServiceExtensions> extensions)
            throws CrossDeviceAuthenticationException {
        try {
            // Gather calling package and lock state
            Signature[] currentSignatures = new Signature[0];
            Signature[] pastSignatures = new Signature[0];
            int schemeVersion = SigningDetails.SignatureSchemeVersion.UNKNOWN;
            try {
                final PackageInfo packageInfo =
                        mPackageManager.getPackageInfoAsUser(
                                requestingPackageName,
                                PackageManager.PackageInfoFlags.of(
                                        PackageManager.GET_SIGNING_CERTIFICATES),
                                userId.getIdentifier());
                if (packageInfo != null && packageInfo.signingInfo != null) {
                    currentSignatures = packageInfo.signingInfo.getApkContentsSigners();
                    final SigningDetails localDetails = packageInfo.signingInfo.getSigningDetails();
                    if (localDetails != null) {
                        schemeVersion = localDetails.getSignatureSchemeVersion();
                    }
                    if (!packageInfo.signingInfo.hasMultipleSigners()) {
                        pastSignatures = packageInfo.signingInfo.getSigningCertificateHistory();
                    }
                }
            } catch (PackageManager.NameNotFoundException e) {
                Slog.e(TAG, "Package not found during serialization: " + requestingPackageName, e);
            }

            List<String> aliases = new ArrayList<>();
            try {
                final PackageManager.Property property = mPackageManager.getProperty(
                        AuthenticationPolicyManager.PROPERTY_CROSS_DEVICE_TRUSTED_PACKAGES,
                        requestingPackageName);
                if (property != null && property.isString()) {
                    String value = property.getString();
                    if (value != null && !value.isEmpty()) {
                        aliases = Arrays.asList(value.split(","));
                    }
                }
            } catch (PackageManager.NameNotFoundException e) {
                Slog.w(TAG, "Aliases property could not be parsed", e);
            }

            final List<String> roles = new ArrayList<>();
            for (String role : CallingPackage.SUPPORTED_ROLES) {
                try {
                    List<String> holders = mRoleSupplier.getRoleHolders(role, userId);
                    if (holders != null && holders.contains(requestingPackageName)) {
                        roles.add(role);
                    }
                } catch (Throwable t) {
                    Slog.w(TAG, "Failed to check role " + role + " for "
                            + requestingPackageName, t);
                }
            }

            final boolean isSecure = mKeyguardManager.isDeviceSecure(userId.getIdentifier());
            final boolean isLocked = mKeyguardManager.isDeviceLocked(userId.getIdentifier());

            final ByteArrayOutputStream baos = new ByteArrayOutputStream();
            final ProtoOutputStream proto = new ProtoOutputStream(baos);

            proto.write(CrossDeviceAuthenticatedMessageProto.UUID,
                    CrossDeviceAuthenticationSourceDeviceInfo.getBytesFromUuid(uuid));

            // Calling package info sub-token
            final long callingPackageToken =
                    proto.start(CrossDeviceAuthenticatedMessageProto.CALLING_PACKAGE);
            proto.write(CallingPackageProto.PACKAGE_NAME, requestingPackageName);
            if (currentSignatures != null) {
                for (Signature sig : currentSignatures) {
                    proto.write(CallingPackageProto.CURRENT_SIGNATURES, sig.toByteArray());
                }
            }
            if (pastSignatures != null) {
                for (Signature sig : pastSignatures) {
                    proto.write(CallingPackageProto.PAST_SIGNATURES, sig.toByteArray());
                }
            }
            proto.write(CallingPackageProto.SIGNATURE_SCHEME_VERSION, schemeVersion);
            proto.write(CallingPackageProto.CALLING_PACKAGE_WAS_IN_FOREGROUND,
                    isCallingPackageInForeground(requestingPackageName, userId.getIdentifier()));
            for (String alias : aliases) {
                proto.write(CallingPackageProto.PACKAGE_NAME_ALIASES, alias);
            }
            for (String role : roles) {
                proto.write(CallingPackageProto.ROLES, role);
            }
            if (userId != null && userId.getIdentifier() != UserHandle.USER_NULL) {
                final long userIdToken = proto.start(CallingPackageProto.USER_ID);
                proto.write(UserIdProto.VALUE, userId.getIdentifier());
                proto.write(UserIdProto.IS_SET, true);
                proto.end(userIdToken);
            }
            proto.end(callingPackageToken);

            // Device characteristics
            final long deviceTypeToken = proto.start(
                    CrossDeviceAuthenticatedMessageProto.DEVICE_TYPE);
            proto.write(DeviceTypeProto.IS_PC,
                    mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC));
            proto.write(DeviceTypeProto.IS_WATCH,
                    mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH));
            proto.write(DeviceTypeProto.IS_AUTOMOTIVE,
                    mPackageManager.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE));
            proto.write(DeviceTypeProto.IS_XR_PERIPHERAL,
                    mPackageManager.hasSystemFeature(PackageManager.FEATURE_XR_PERIPHERAL));
            proto.end(deviceTypeToken);

            // Device lock state
            final long deviceLockStateToken =
                    proto.start(CrossDeviceAuthenticatedMessageProto.DEVICE_LOCK_STATE);
            proto.write(DeviceLockStateProto.IS_DEVICE_SECURE, isSecure);
            proto.write(DeviceLockStateProto.IS_DEVICE_LOCKED, isLocked);
            proto.end(deviceLockStateToken);

            // Service extensions
            if (extensions != null && !extensions.isEmpty()) {
                final long extensionsToken = proto.start(
                        CrossDeviceAuthenticatedMessageProto.PROTECTED_SERVICE_EXTENSIONS);
                for (ProtectedServiceExtensions extension : extensions) {
                    extension.evaluate(proto, associationInfo, userId, requestingPackageName);
                }
                proto.end(extensionsToken);
            }

            proto.flush();
            return baos.toByteArray();
        } catch (Throwable t) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                    "Failed to serialize fully populated device state", t);
        }
    }

    /** Constructs the full proto payload from simulated device state. */
    public byte[] serializeSimulatedDeviceState(
            @NonNull CrossDeviceAuthenticationSourceDeviceInfo deviceProps)
            throws CrossDeviceAuthenticationException {
        try {
            final ByteArrayOutputStream baos = new ByteArrayOutputStream();
            final ProtoOutputStream proto = new ProtoOutputStream(baos);

            // UUID
            proto.write(CrossDeviceAuthenticatedMessageProto.UUID, deviceProps.getUuidBytes());

            // Calling package info
            final long callingPackageToken =
                    proto.start(CrossDeviceAuthenticatedMessageProto.CALLING_PACKAGE);
            proto.write(
                    CrossDeviceAuthenticatedMessageProto.CallingPackageProto.PACKAGE_NAME,
                    deviceProps.getPackageName());
            if (deviceProps.getCurrentSignatures() != null) {
                for (Signature sig : deviceProps.getCurrentSignatures()) {
                    proto.write(
                            CallingPackageProto.CURRENT_SIGNATURES,
                            sig.toByteArray());
                }
            }
            if (deviceProps.getPastSignatures() != null) {
                for (Signature sig : deviceProps.getPastSignatures()) {
                    proto.write(
                            CallingPackageProto.PAST_SIGNATURES,
                            sig.toByteArray());
                }
            }
            proto.write(
                    CallingPackageProto.SIGNATURE_SCHEME_VERSION,
                    deviceProps.getSignatureSchemeVersion());
            proto.write(CrossDeviceAuthenticatedMessageProto.CallingPackageProto.CALLING_PACKAGE_WAS_IN_FOREGROUND,
                    deviceProps.isCallingPackageInForeground());
            if (deviceProps.getCallingPackageAliases() != null) {
                for (String alias : deviceProps.getCallingPackageAliases()) {
                    proto.write(
                            CallingPackageProto.PACKAGE_NAME_ALIASES,
                            alias);
                }
            }
            if (deviceProps.getRoles() != null) {
                for (String role : deviceProps.getRoles()) {
                    proto.write(
                            CallingPackageProto.ROLES,
                            role);
                }
            }
            if (deviceProps.getUserId() != UserHandle.USER_NULL) {
                final long userIdToken = proto.start(CallingPackageProto.USER_ID);
                proto.write(UserIdProto.VALUE, deviceProps.getUserId());
                proto.write(UserIdProto.IS_SET, true);
                proto.end(userIdToken);
            }
            proto.end(callingPackageToken);

            // Device characteristics
            final long deviceTypeToken = proto.start(
                    CrossDeviceAuthenticatedMessageProto.DEVICE_TYPE);
            proto.write(CrossDeviceAuthenticatedMessageProto.DeviceTypeProto.IS_PC,
                    deviceProps.isDevicePc());
            proto.write(CrossDeviceAuthenticatedMessageProto.DeviceTypeProto.IS_WATCH,
                    deviceProps.isDeviceWatch());
            proto.write(CrossDeviceAuthenticatedMessageProto.DeviceTypeProto.IS_AUTOMOTIVE,
                    deviceProps.isDeviceAutomotive());
            proto.write(CrossDeviceAuthenticatedMessageProto.DeviceTypeProto.IS_XR_PERIPHERAL,
                    deviceProps.isDeviceXrPeripheral());
            proto.end(deviceTypeToken);

            // Device lock state
            final long deviceLockStateToken =
                    proto.start(CrossDeviceAuthenticatedMessageProto.DEVICE_LOCK_STATE);
            proto.write(CrossDeviceAuthenticatedMessageProto.DeviceLockStateProto.IS_DEVICE_SECURE,
                    deviceProps.isDeviceSecure());
            proto.write(CrossDeviceAuthenticatedMessageProto.DeviceLockStateProto.IS_DEVICE_LOCKED,
                    deviceProps.isDeviceLocked());
            proto.end(deviceLockStateToken);

            // Service extensions
            if (deviceProps.getProtectedServiceExtensions() != null
                    && deviceProps.getProtectedServiceExtensions()
                            .getComputerControlSourceDeviceInfo() != null) {
                final ComputerControlSourceDeviceInfo ccExt =
                        deviceProps.getProtectedServiceExtensions()
                                .getComputerControlSourceDeviceInfo();
                final long extensionsToken = proto.start(
                        CrossDeviceAuthenticatedMessageProto.PROTECTED_SERVICE_EXTENSIONS);
                final long ccToken = proto.start(
                        ProtectedServiceExtensionsProto.COMPUTER_CONTROL);
                proto.write(ComputerControlExtensionProto.ALLOWS_COMPUTER_CONTROL,
                        ccExt.allowsComputerControl());
                if (ccExt.getErrorMessage() != null) {
                    proto.write(ComputerControlExtensionProto.ERROR_MESSAGE,
                            ccExt.getErrorMessage());
                }
                proto.end(ccToken);
                proto.end(extensionsToken);
            }

            proto.flush();
            return baos.toByteArray();
        } catch (Throwable t) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                    "Failed to serialize simulated device state", t);
        }
    }

    /** Deserializes an incoming byte payload into the internal message type. */
    public CrossDeviceAuthenticationSourceDeviceInfo deserialize(byte[] payload)
            throws CrossDeviceAuthenticationException {
        final Instant timestamp = Instant.now(mClock);

        byte[] uuid = null;
        String packageName = null;
        List<Signature> currentSignatures = new ArrayList<>();
        List<Signature> pastSignatures = new ArrayList<>();
        int signatureSchemeVersion = SigningDetails.SignatureSchemeVersion.UNKNOWN;
        List<String> aliases = new ArrayList<>();
        List<String> roles = new ArrayList<>();
        boolean wasCallingPackageInForeground = false;
        boolean isDeviceSecure = false;
        boolean isDeviceLocked = false;
        boolean isPc = false;
        boolean isWatch = false;
        boolean isAutomotive = false;
        boolean isXrPeripheral = false;
        int userId = UserHandle.USER_NULL;
        boolean hasExtensions = false;
        boolean allowsComputerControl = false;
        String computerControlErrorMessage = null;

        try {
            final ProtoInputStream proto = new ProtoInputStream(new ByteArrayInputStream(payload));
            while (true) {
                switch (proto.nextField()) {
                    case (int) CrossDeviceAuthenticatedMessageProto.UUID:
                        uuid = proto.readBytes(CrossDeviceAuthenticatedMessageProto.UUID);
                        break;

                    case (int) CrossDeviceAuthenticatedMessageProto.CALLING_PACKAGE:
                        final long callingPackageToken =
                                proto.start(CrossDeviceAuthenticatedMessageProto.CALLING_PACKAGE);
                        while (true) {
                            final int nextField = proto.nextField();
                            if (nextField == ProtoInputStream.NO_MORE_FIELDS) {
                                break;
                            }
                            switch (nextField) {
                                case (int) CallingPackageProto.PACKAGE_NAME:
                                    packageName = proto.readString(CallingPackageProto.PACKAGE_NAME);
                                    break;
                                case (int) CallingPackageProto.CURRENT_SIGNATURES:
                                    currentSignatures.add(
                                            new Signature(
                                                    proto.readBytes(CallingPackageProto.CURRENT_SIGNATURES)));
                                    break;
                                case (int) CallingPackageProto.PAST_SIGNATURES:
                                    pastSignatures.add(
                                            new Signature(
                                                    proto.readBytes(CallingPackageProto.PAST_SIGNATURES)));
                                    break;
                                case (int) CallingPackageProto.SIGNATURE_SCHEME_VERSION:
                                    signatureSchemeVersion = proto.readInt(
                                            CallingPackageProto.SIGNATURE_SCHEME_VERSION);
                                    break;
                                case (int) CallingPackageProto.CALLING_PACKAGE_WAS_IN_FOREGROUND:
                                    wasCallingPackageInForeground = proto.readBoolean(
                                            CallingPackageProto.CALLING_PACKAGE_WAS_IN_FOREGROUND);
                                    break;
                                case (int) CallingPackageProto.PACKAGE_NAME_ALIASES:
                                    aliases.add(proto.readString(
                                            CallingPackageProto.PACKAGE_NAME_ALIASES));
                                    break;
                                case (int) CallingPackageProto.ROLES:
                                    roles.add(proto.readString(
                                            CallingPackageProto.ROLES));
                                    break;
                                case (int) CallingPackageProto.USER_ID:
                                    final long userIdToken =
                                            proto.start(CallingPackageProto.USER_ID);
                                    int tempUserId = 0; // VALUE will be unset if 0 and IS_SET
                                    boolean isSet = false;
                                    while (true) {
                                        final int nextUserIdField = proto.nextField();
                                        if (nextUserIdField == ProtoInputStream.NO_MORE_FIELDS) {
                                            break;
                                        }
                                        switch (nextUserIdField) {
                                            case (int) UserIdProto.VALUE:
                                                tempUserId = proto.readInt(UserIdProto.VALUE);
                                                break;
                                            case (int) UserIdProto.IS_SET:
                                                isSet = proto.readBoolean(UserIdProto.IS_SET);
                                                break;
                                        }
                                    }
                                    proto.end(userIdToken);
                                    if (isSet) {
                                        userId = tempUserId;
                                    }
                                    break;
                            }
                        }
                        proto.end(callingPackageToken);
                        break;

                    case (int) CrossDeviceAuthenticatedMessageProto.DEVICE_TYPE:
                        final long deviceTypeToken =
                                proto.start(CrossDeviceAuthenticatedMessageProto.DEVICE_TYPE);
                        while (true) {
                            final int nextField = proto.nextField();
                            if (nextField == ProtoInputStream.NO_MORE_FIELDS) {
                                break;
                            }
                            switch (nextField) {
                                case (int) DeviceTypeProto.IS_PC:
                                    isPc = proto.readBoolean(DeviceTypeProto.IS_PC);
                                    break;
                                case (int) DeviceTypeProto.IS_WATCH:
                                    isWatch = proto.readBoolean(DeviceTypeProto.IS_WATCH);
                                    break;
                                case (int) DeviceTypeProto.IS_AUTOMOTIVE:
                                    isAutomotive = proto.readBoolean(DeviceTypeProto.IS_AUTOMOTIVE);
                                    break;
                                case (int) DeviceTypeProto.IS_XR_PERIPHERAL:
                                    isXrPeripheral = proto.readBoolean(DeviceTypeProto.IS_XR_PERIPHERAL);
                                    break;
                            }
                        }
                        proto.end(deviceTypeToken);
                        break;

                    case (int) CrossDeviceAuthenticatedMessageProto.DEVICE_LOCK_STATE:
                        final long deviceLockStateToken = proto.start(
                                CrossDeviceAuthenticatedMessageProto.DEVICE_LOCK_STATE);
                        while (true) {
                            final int nextField = proto.nextField();
                            if (nextField == ProtoInputStream.NO_MORE_FIELDS) {
                                break;
                            }
                            switch (nextField) {
                                case (int) DeviceLockStateProto.IS_DEVICE_SECURE:
                                    isDeviceSecure = proto.readBoolean(DeviceLockStateProto.IS_DEVICE_SECURE);
                                    break;
                                case (int) DeviceLockStateProto.IS_DEVICE_LOCKED:
                                    isDeviceLocked = proto.readBoolean(DeviceLockStateProto.IS_DEVICE_LOCKED);
                                    break;
                            }
                        }
                        proto.end(deviceLockStateToken);
                        break;

                    case (int) CrossDeviceAuthenticatedMessageProto.PROTECTED_SERVICE_EXTENSIONS:
                        hasExtensions = true;
                        final long extensionsToken = proto.start(
                                CrossDeviceAuthenticatedMessageProto.PROTECTED_SERVICE_EXTENSIONS);
                        while (true) {
                            final int nextField = proto.nextField();
                            if (nextField == ProtoInputStream.NO_MORE_FIELDS) {
                                break;
                            }
                            switch (nextField) {
                                case (int) ProtectedServiceExtensionsProto.COMPUTER_CONTROL:
                                    final long ccToken = proto.start(
                                            ProtectedServiceExtensionsProto.COMPUTER_CONTROL);
                                    while (true) {
                                        final int ccField = proto.nextField();
                                        if (ccField == ProtoInputStream.NO_MORE_FIELDS) {
                                            break;
                                        }
                                        switch (ccField) {
                                            case (int) ComputerControlExtensionProto
                                                    .ALLOWS_COMPUTER_CONTROL:
                                                allowsComputerControl = proto.readBoolean(
                                                        ComputerControlExtensionProto
                                                                .ALLOWS_COMPUTER_CONTROL);
                                                break;
                                            case (int) ComputerControlExtensionProto
                                                    .ERROR_MESSAGE:
                                                computerControlErrorMessage = proto.readString(
                                                        ComputerControlExtensionProto
                                                                .ERROR_MESSAGE);
                                                break;
                                        }
                                    }
                                    proto.end(ccToken);
                                    break;
                            }
                        }
                        proto.end(extensionsToken);
                        break;

                    case ProtoInputStream.NO_MORE_FIELDS:
                        final CrossDeviceAuthenticationSourceDeviceInfo.Builder builder =
                                new CrossDeviceAuthenticationSourceDeviceInfo.Builder(uuid)
                                        .setPackageName(packageName)
                                        .setCurrentSignatures(currentSignatures)
                                        .setPastSignatures(pastSignatures)
                                        .setSignatureSchemeVersion(signatureSchemeVersion)
                                        .setCallingPackageAliases(aliases)
                                        .setRoles(roles)
                                        .setCallingPackageInForeground(
                                                wasCallingPackageInForeground)
                                        .setTimestamp(timestamp)
                                        .setDevicePc(isPc)
                                        .setDeviceWatch(isWatch)
                                        .setDeviceAutomotive(isAutomotive)
                                        .setDeviceXrPeripheral(isXrPeripheral)
                                        .setDeviceSecure(isDeviceSecure)
                                        .setDeviceLocked(isDeviceLocked)
                                        .setUserId(userId);
                        if (hasExtensions) {
                            final ComputerControlSourceDeviceInfo.Builder ccBuilder =
                                    new ComputerControlSourceDeviceInfo.Builder();
                            if (allowsComputerControl) {
                                ccBuilder.setAllowsComputerControl(true);
                            } else {
                                ccBuilder.setErrorMessage(computerControlErrorMessage);
                            }
                            final CrossDeviceAuthenticationSourceDeviceInfo
                                    .ProtectedServiceExtensions.Builder extBuilder =
                                    new CrossDeviceAuthenticationSourceDeviceInfo
                                            .ProtectedServiceExtensions.Builder()
                                            .setComputerControlSourceDeviceInfo(ccBuilder.build());
                            builder.setProtectedServiceExtensions(extBuilder.build());
                        }
                        return builder.build();
                }
            }
        } catch (Throwable t) {
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_SERIALIZATION_FAILED,
                    "Failed to deserialize internal proto bytes", t);
        }
    }

    /** Maps the internal message type into the public CrossDeviceAuthenticatedMessage. */
    public CrossDeviceAuthenticatedMessage toMessage(
            @NonNull CrossDeviceAuthenticationSourceDeviceInfo internalPayload,
            @NonNull DeviceId deviceId) {
        return new CrossDeviceAuthenticatedMessage.Builder(deviceId)
                .setDeviceSecure(internalPayload.isDeviceSecure())
                .setDeviceLocked(internalPayload.isDeviceLocked())
                .setTimestamp(internalPayload.getTimestamp())
                .setCallingPackage(new CrossDeviceAuthenticatedMessage.CallingPackage(
                        internalPayload.getPackageName(),
                        internalPayload.getSigningDetails(),
                        UserHandle.of(internalPayload.getUserId()),
                        new ArraySet<>(internalPayload.getRoles())))
                .setCallingPackageInForeground(internalPayload.isCallingPackageInForeground())
                .build();
    }

    private boolean isCallingPackageInForeground(@NonNull String packageName,
            @UserIdInt int userId) {
        try {
            final List<ActivityManager.RunningAppProcessInfo> procs =
                    ActivityManager.getService().getRunningAppProcesses();

            if (procs == null) {
                Slog.w(TAG, "No running app processes found");
                return false;
            }

            for (ActivityManager.RunningAppProcessInfo proc : procs) {
                if (proc.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                    if (proc.pkgList != null && (userId == UserHandle.USER_ALL
                            || UserHandle.getUserId(proc.uid) == userId)) {
                        for (String pkg : proc.pkgList) {
                            if (packageName.equals(pkg)) {
                                return true;
                            }
                        }
                    }
                }
            }
        } catch (RemoteException e) {
            Slog.w(TAG, "Failed to get running app processes", e);
        }
        return false;
    }
}
