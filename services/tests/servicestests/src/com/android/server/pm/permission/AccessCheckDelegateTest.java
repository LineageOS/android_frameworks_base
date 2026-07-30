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

package com.android.server.pm.permission;

import static com.android.server.accessibility.Flags.FLAG_ENABLE_CONCURRENT_UI_AUTOMATION;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.AppOpsManager;
import android.app.PropertyInvalidatedCache;
import android.content.AttributionSource;
import android.content.pm.PackageManager;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.runner.AndroidJUnit4;

import com.android.server.pm.permission.AccessCheckDelegate.AccessCheckDelegateImpl;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicReference;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class AccessCheckDelegateTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private AccessCheckDelegateImpl mDelegate;
    private static final int TEST_UID_1 = 10101;
    private static final int TEST_UID_2 = 10102;
    private static final String TEST_PKG_1 = "test.package.1";
    private static final String TEST_PKG_2 = "test.package.2";
    private static final String TEST_MESSAGE = "msg";
    private static final int OP_SEND_SMS = AppOpsManager.OP_SEND_SMS;

    @Before
    public void setUp() {
        // PropertyInvalidatedCache writes to system properties, which fails in non-system-server
        // test processes due to permission restrictions. Enabling test mode redirects these
        // writes to local memory.
        PropertyInvalidatedCache.setTestMode(true);
        mDelegate = new AccessCheckDelegateImpl();
    }

    @After
    public void tearDown() {
        try {
            PropertyInvalidatedCache.setTestMode(false);
        } catch (IllegalStateException e) {
            // Ignore if it was already false
        }
    }

    @Test
    public void testNoteProxyOperation_noDelegation() {
        AttributionSource clientSource = new AttributionSource.Builder(TEST_UID_2)
                .setPackageName(TEST_PKG_2)
                .build();
        AttributionSource proxySource = new AttributionSource.Builder(TEST_UID_1)
                .setPackageName(TEST_PKG_1)
                .setNext(clientSource)
                .build();

        AtomicReference<AttributionSource> receivedSource = new AtomicReference<>();
        mDelegate.noteProxyOperation(OP_SEND_SMS, proxySource, false, TEST_MESSAGE, false, false,
                (code, source, collectAsync, msg, collectMsg, skip) -> {
                    receivedSource.set(source);
                    return null;
                });

        assertNotNull(receivedSource.get());
        assertEquals(TEST_UID_1, receivedSource.get().getUid());
        assertEquals(TEST_PKG_1, receivedSource.get().getPackageName());
        assertNotNull(receivedSource.get().getNext());
        assertEquals(TEST_UID_2, receivedSource.get().getNext().getUid());
        assertEquals(TEST_PKG_2, receivedSource.get().getNext().getPackageName());
    }

    @Test
    public void testNoteProxyOperation_clientIsDelegate() {
        mDelegate.setShellPermissionDelegate(TEST_UID_2, TEST_PKG_2,
                new String[]{android.Manifest.permission.SEND_SMS});

        AttributionSource clientSource = new AttributionSource.Builder(TEST_UID_2)
                .setPackageName(TEST_PKG_2)
                .build();
        AttributionSource proxySource = new AttributionSource.Builder(TEST_UID_1)
                .setPackageName(TEST_PKG_1)
                .setNext(clientSource)
                .build();

        AtomicReference<AttributionSource> receivedSource = new AtomicReference<>();
        mDelegate.noteProxyOperation(OP_SEND_SMS, proxySource, false, TEST_MESSAGE, false, false,
                (code, source, collectAsync, msg, collectMsg, skip) -> {
                    receivedSource.set(source);
                    return null;
                });

        assertNotNull(receivedSource.get());
        assertEquals(TEST_UID_1, receivedSource.get().getUid());
        assertEquals(TEST_PKG_1, receivedSource.get().getPackageName());

        AttributionSource next = receivedSource.get().getNext();
        assertNotNull(next);
        int expectedShellUid = UserHandle.getUid(
                UserHandle.getUserId(TEST_UID_2), Process.SHELL_UID);
        assertEquals(expectedShellUid, next.getUid());
        assertEquals(AccessCheckDelegateImpl.SHELL_PKG, next.getPackageName());
    }

    @Test
    public void testNoteProxyOperation_proxyIsDelegate() {
        mDelegate.setShellPermissionDelegate(TEST_UID_1, TEST_PKG_1,
                new String[]{android.Manifest.permission.SEND_SMS});

        AttributionSource clientSource = new AttributionSource.Builder(TEST_UID_2)
                .setPackageName(TEST_PKG_2)
                .build();
        AttributionSource proxySource = new AttributionSource.Builder(TEST_UID_1)
                .setPackageName(TEST_PKG_1)
                .setNext(clientSource)
                .build();

        AtomicReference<AttributionSource> receivedSource = new AtomicReference<>();
        mDelegate.noteProxyOperation(OP_SEND_SMS, proxySource, false, TEST_MESSAGE, false, false,
                (code, source, collectAsync, msg, collectMsg, skip) -> {
                    receivedSource.set(source);
                    return null;
                });

        assertNotNull(receivedSource.get());
        int expectedShellUid = UserHandle.getUid(
                UserHandle.getUserId(TEST_UID_1), Process.SHELL_UID);
        assertEquals(expectedShellUid, receivedSource.get().getUid());
        assertEquals(AccessCheckDelegateImpl.SHELL_PKG, receivedSource.get().getPackageName());

        AttributionSource next = receivedSource.get().getNext();
        assertNotNull(next);
        assertEquals(TEST_UID_2, next.getUid());
        assertEquals(TEST_PKG_2, next.getPackageName());
    }

    @Test
    public void testNoteProxyOperation_bothAreDelegates() {
        mDelegate.setShellPermissionDelegate(TEST_UID_1, TEST_PKG_1,
                new String[]{android.Manifest.permission.SEND_SMS});
        mDelegate.setShellPermissionDelegate(TEST_UID_2, TEST_PKG_2,
                new String[]{android.Manifest.permission.SEND_SMS});

        AttributionSource clientSource = new AttributionSource.Builder(TEST_UID_2)
                .setPackageName(TEST_PKG_2)
                .build();
        AttributionSource proxySource = new AttributionSource.Builder(TEST_UID_1)
                .setPackageName(TEST_PKG_1)
                .setNext(clientSource)
                .build();

        AtomicReference<AttributionSource> receivedSource = new AtomicReference<>();
        mDelegate.noteProxyOperation(OP_SEND_SMS, proxySource, false, TEST_MESSAGE, false, false,
                (code, source, collectAsync, msg, collectMsg, skip) -> {
                    receivedSource.set(source);
                    return null;
                });

        assertNotNull(receivedSource.get());
        int expectedShellUid1 = UserHandle.getUid(
                UserHandle.getUserId(TEST_UID_1), Process.SHELL_UID);
        assertEquals(expectedShellUid1, receivedSource.get().getUid());
        assertEquals(AccessCheckDelegateImpl.SHELL_PKG, receivedSource.get().getPackageName());

        AttributionSource next = receivedSource.get().getNext();
        assertNotNull(next);
        int expectedShellUid2 = UserHandle.getUid(
                UserHandle.getUserId(TEST_UID_2), Process.SHELL_UID);
        assertEquals(expectedShellUid2, next.getUid());
        assertEquals(AccessCheckDelegateImpl.SHELL_PKG, next.getPackageName());
    }

    @Test
    @EnableFlags(FLAG_ENABLE_CONCURRENT_UI_AUTOMATION)
    public void testCheckPermission_secondaryUserDelegate_doesNotApplyForOtherUser() {
        int secondaryUserId = 10;
        int secondaryUserUid = UserHandle.getUid(secondaryUserId, TEST_UID_1);
        mDelegate.setShellPermissionDelegate(secondaryUserUid, TEST_PKG_1,
                new String[]{android.Manifest.permission.MANAGE_ROLLBACKS});

        int resultSystem = mDelegate.checkPermission(TEST_PKG_1,
                android.Manifest.permission.MANAGE_ROLLBACKS,
                "default", UserHandle.USER_SYSTEM,
                (pkg, perm, deviceId, uId) -> AccessCheckDelegateImpl.SHELL_PKG.equals(pkg)
                        ? PackageManager.PERMISSION_GRANTED
                        : PackageManager.PERMISSION_DENIED);

        int resultAll = mDelegate.checkPermission(TEST_PKG_1,
                android.Manifest.permission.MANAGE_ROLLBACKS,
                "default", UserHandle.USER_ALL,
                (pkg, perm, deviceId, uId) -> AccessCheckDelegateImpl.SHELL_PKG.equals(pkg)
                        ? PackageManager.PERMISSION_GRANTED
                        : PackageManager.PERMISSION_DENIED);

        assertEquals(PackageManager.PERMISSION_DENIED, resultSystem);
        assertEquals(PackageManager.PERMISSION_DENIED, resultAll);
    }

    @Test
    public void testRemoveShellPermissionDelegate_removesByUid() {
        mDelegate.setShellPermissionDelegate(TEST_UID_1, TEST_PKG_1,
                new String[]{android.Manifest.permission.SEND_SMS});

        // Verify it was added
        assertTrue(mDelegate.isDelegateAndOwnerUid(TEST_UID_1));
        assertTrue(mDelegate.hasShellPermissionDelegate());

        // Remove by UID
        mDelegate.removeShellPermissionDelegate(TEST_UID_1);

        // Verify it was removed successfully by UID
        assertFalse(mDelegate.isDelegateAndOwnerUid(TEST_UID_1));
        assertFalse(mDelegate.hasShellPermissionDelegate());
    }

    @Test
    public void testIsDelegatePackage() {
        mDelegate.setShellPermissionDelegate(TEST_UID_1, TEST_PKG_1,
                new String[]{android.Manifest.permission.SEND_SMS});

        assertTrue(mDelegate.isDelegatePackage(TEST_UID_1, TEST_PKG_1));
        assertFalse(mDelegate.isDelegatePackage(TEST_UID_1, TEST_PKG_2));
        assertFalse(mDelegate.isDelegatePackage(TEST_UID_2, TEST_PKG_1));
    }
}
