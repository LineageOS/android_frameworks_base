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

package com.android.server.pm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.pm.SignedPackage;
import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class InstallSourceTest {

    @Test
    public void testSetRegisteredAppStore() {
        InstallSource source = new InstallSource.Builder()
                .setInstallerPackageName("com.example.installer")
                .build();

        SignedPackage appStore = new SignedPackage("com.example.appstore",
                new byte[] { 1, 2, 3 });
        InstallSource updated = source.setRegisteredAppStore(appStore, true);

        assertEquals(appStore, updated.mRegisteredAppStore);
        assertEquals("com.example.appstore", updated.mRegisteredAppStore.getPackageName());
        assertTrue(updated.mRegisteredAppStoreClaimedUpdateOwner);
        assertEquals("com.example.installer", updated.mInstallerPackageName);

        // Setting same values should return same instance
        assertSame(updated, updated.setRegisteredAppStore(appStore, true));
    }

    @Test
    public void testSetRegisteredAppStore_nullThrows() {
        InstallSource source = new InstallSource.Builder()
                .setInstallerPackageName("com.example.installer")
                .build();

        assertThrows(NullPointerException.class,
                () -> source.setRegisteredAppStore((SignedPackage) null, true));
    }

    @Test
    public void testBuilderSetRegisteredAppStore() {
        SignedPackage appStore = new SignedPackage("com.example.appstore",
                new byte[] { 1, 2, 3 });
        InstallSource source = new InstallSource.Builder()
                .setRegisteredAppStore(appStore)
                .setRegisteredAppStoreClaimedUpdateOwner(true)
                .build();

        assertEquals(appStore, source.mRegisteredAppStore);
        assertTrue(source.mRegisteredAppStoreClaimedUpdateOwner);
    }
}
