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

package com.android.server.security.authenticationpolicy.agent.extensions.impl;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.companion.AssociationInfo;
import android.content.Context;
import android.os.UserHandle;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.extensions.ComputerControlSourceDeviceInfo;
import android.security.authenticationpolicy.extensions.CrossDeviceAuthenticationExtensions;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;

import android.util.Slog;
import android.util.proto.ProtoOutputStream;

import com.android.server.LocalServices;
import com.android.server.companion.virtual.ComputerControlPeripheralManagerInternal;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.ComputerControlExtensionProto;
import com.android.server.security.authenticationpolicy.CrossDeviceAuthenticatedMessageProto.ProtectedServiceExtensionsProto;
import com.android.server.security.authenticationpolicy.agent.extensions.ProtectedServiceExtensions;

/** Implementation of {@link ProtectedServiceExtensions} for the ComputerControl API. */
@Hide
public class ComputerControlExtension implements ProtectedServiceExtensions {

    private static final String TAG = "ComputerControlExtension";

    private static final String CC_UNAVAILABLE_ERROR =
            "Computer Control is unavailable or threw an unexpected error";
    private static final String NOTIFICATION_MISSING_ERROR =
            "Caller is not displaying required notification";

    private ComputerControlPeripheralManagerInternal mCCPeripheralManager;

    public ComputerControlExtension() {}

    @Override
    public void onInit(@NonNull Context context) {
        mCCPeripheralManager =
                LocalServices.getService(ComputerControlPeripheralManagerInternal.class);
    }

    @Override
    public void evaluate(
            @NonNull ProtoOutputStream proto,
            @NonNull AssociationInfo associationInfo,
            @NonNull UserHandle user,
            @NonNull String requestingPackageName) {
        String errorMessage = CC_UNAVAILABLE_ERROR;
        try {
            errorMessage = evaluate(associationInfo, user, requestingPackageName);
        } catch (Throwable t) {
            Slog.e(TAG, "Failed to evaluate computer control extension", t);
        }

        final long token = proto.start(ProtectedServiceExtensionsProto.COMPUTER_CONTROL);
        if (errorMessage != null) {
            proto.write(ComputerControlExtensionProto.ALLOWS_COMPUTER_CONTROL, false);
            proto.write(ComputerControlExtensionProto.ERROR_MESSAGE, errorMessage);
        } else {
            proto.write(ComputerControlExtensionProto.ALLOWS_COMPUTER_CONTROL, true);
        }
        proto.end(token);
    }

    private String evaluate(
            @NonNull AssociationInfo associationInfo,
            @NonNull UserHandle user,
            @NonNull String requestingPackageName) {
        if (mCCPeripheralManager == null) {
            return CC_UNAVAILABLE_ERROR;
        }
        if (!mCCPeripheralManager.hasComputerControlPeripheralNotification(
                requestingPackageName, user.getIdentifier(), associationInfo.getId())) {
            return NOTIFICATION_MISSING_ERROR;
        }

        return null;
    }

    @Override
    public boolean isRequired(@NonNull CrossDeviceAuthenticationExtensions extensions) {
        return extensions.requiresComputerControl();
    }

    @Override
    public void verify(@NonNull CrossDeviceAuthenticationSourceDeviceInfo payload)
            throws CrossDeviceAuthenticationException {
        final CrossDeviceAuthenticationSourceDeviceInfo.ProtectedServiceExtensions extensions =
                payload.getProtectedServiceExtensions();
        final ComputerControlSourceDeviceInfo ccExt =
                extensions != null ? extensions.getComputerControlSourceDeviceInfo() : null;
        final boolean allows = ccExt != null && ccExt.allowsComputerControl();

        if (!allows) {
            final String errorMsg =
                    (ccExt != null && ccExt.getErrorMessage() != null)
                            ? ccExt.getErrorMessage()
                            : CC_UNAVAILABLE_ERROR;
            throw new CrossDeviceAuthenticationException(
                    CrossDeviceAuthenticationException.ERROR_UNAUTHORIZED, errorMsg);
        }
    }
}
