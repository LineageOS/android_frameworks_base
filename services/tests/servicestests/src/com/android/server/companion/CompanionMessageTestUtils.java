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

package com.android.server.companion;

import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Bundle;

/**
 * Static test utilities for companion message tests.
 */
final class CompanionMessageTestUtils {

    private CompanionMessageTestUtils() {}

    static ResolveInfo createResolveInfo(String packageName, String serviceName,
                                          String permission, String messageTypeStr) {
        ResolveInfo resolveInfo = new ResolveInfo();
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = packageName;
        serviceInfo.name = serviceName;
        serviceInfo.permission = permission;
        if (messageTypeStr != null) {
            serviceInfo.metaData = new Bundle();
            serviceInfo.metaData.putString(
                    CompanionMessageServiceCatalog.META_DATA_RECEIVING_MESSAGE_TYPE,
                    messageTypeStr);
        }
        resolveInfo.serviceInfo = serviceInfo;
        return resolveInfo;
    }
}
