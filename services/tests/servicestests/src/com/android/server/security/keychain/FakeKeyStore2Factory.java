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

package com.android.server.security.keychain;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.security.KeyStore2;
import android.system.keystore2.Domain;
import android.system.keystore2.KeyDescriptor;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

public class FakeKeyStore2Factory {

    private static class GrantInfo {
        final KeyDescriptor mDescriptor;
        final int mUid;
        final int mAccessVector;

        GrantInfo(KeyDescriptor descriptor, int uid, int accessVector) {
            mDescriptor = descriptor;
            mUid = uid;
            mAccessVector = accessVector;
        }
    }

    /**
     * Creates a fake KeyStore2 instance.
     */
    public static KeyStore2 create() throws Exception {
        KeyStore2 mock = mock(KeyStore2.class);
        Map<Long, GrantInfo> grants = new HashMap<>();
        AtomicLong nextGrantId = new AtomicLong(1);

        when(mock.grant(any(KeyDescriptor.class), anyInt(), anyInt())).thenAnswer(invocation -> {
            KeyDescriptor descriptor = invocation.getArgument(0);
            int uid = invocation.getArgument(1);
            int accessVector = invocation.getArgument(2);

            long grantId = nextGrantId.getAndIncrement();
            grants.put(grantId, new GrantInfo(descriptor, uid, accessVector));

            KeyDescriptor result = new KeyDescriptor();
            result.domain = Domain.GRANT;
            result.nspace = grantId;
            return result;
        });

        doAnswer(invocation -> {
            KeyDescriptor descriptor = invocation.getArgument(0);
            int uid = invocation.getArgument(1);

            grants.entrySet().removeIf(entry -> {
                GrantInfo info = entry.getValue();
                return info.mUid == uid && info.mDescriptor.alias.equals(descriptor.alias);
            });
            return null;
        }).when(mock).ungrant(any(KeyDescriptor.class), anyInt());

        return mock;
    }
}
