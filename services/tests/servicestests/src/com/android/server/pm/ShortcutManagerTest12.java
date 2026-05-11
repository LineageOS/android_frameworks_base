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

import static com.android.server.pm.shortcutmanagertest.ShortcutManagerTestUtils.assertExpectException;
import static com.android.server.pm.shortcutmanagertest.ShortcutManagerTestUtils.list;

import static org.junit.Assert.assertTrue;

import android.content.pm.ShortcutInfo;
import android.os.PersistableBundle;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for shortcut size validation.
 *
 * atest FrameworksServicesTests:com.android.server.pm.ShortcutManagerTest12
 */
@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ShortcutManagerTest12 extends BaseShortcutManagerTest {

    private static final int MAX_SHORTCUT_TOTAL_SIZE_BYTES = 32 * 1024;

    private ShortcutInfo makeLargeShortcut(String id, int extrasSize) {
        ShortcutInfo.Builder b = new ShortcutInfo.Builder(mClientContext, id)
                .setShortLabel("label-" + id)
                .setIntent(makeIntent("action", ShortcutActivity.class));

        if (extrasSize > 0) {
            PersistableBundle extras = new PersistableBundle();
            StringBuilder sb = new StringBuilder(extrasSize);
            for (int i = 0; i < extrasSize; i++) {
                sb.append('a');
            }
            extras.putString("large_field", sb.toString());
            b.setExtras(extras);
        }
        ShortcutInfo si = b.build();
        si.setTimestamp(mInjectedCurrentTimeMillis);
        return si;
    }

    @Test
    public void testSetDynamicShortcuts_sizeValidation() {
        setCaller(CALLING_PACKAGE_1, USER_10);

        // Within limit (1KB of extras, total size will be slightly more but well within 32KB)
        assertTrue(mManager.setDynamicShortcuts(list(makeLargeShortcut("s1", 1024))));

        // Exceed limit (32KB of extras, total size will definitely exceed 32KB)
        ShortcutInfo largeShortcut = makeLargeShortcut("large", MAX_SHORTCUT_TOTAL_SIZE_BYTES);
        assertExpectException(IllegalArgumentException.class, "too large", () -> {
            mManager.setDynamicShortcuts(list(largeShortcut));
        });
    }

    @Test
    public void testAddDynamicShortcuts_sizeValidation() {
        setCaller(CALLING_PACKAGE_1, USER_10);

        // Exceed limit
        ShortcutInfo largeShortcut = makeLargeShortcut("large", MAX_SHORTCUT_TOTAL_SIZE_BYTES);
        assertExpectException(IllegalArgumentException.class, "too large", () -> {
            mManager.addDynamicShortcuts(list(largeShortcut));
        });
    }

    @Test
    public void testUpdateShortcuts_sizeValidation() {
        setCaller(CALLING_PACKAGE_1, USER_10);
        mManager.setDynamicShortcuts(list(makeShortcut("s1")));

        // Exceed limit
        ShortcutInfo largeShortcut = makeLargeShortcut("s1", MAX_SHORTCUT_TOTAL_SIZE_BYTES);
        assertExpectException(IllegalArgumentException.class, "too large", () -> {
            mManager.updateShortcuts(list(largeShortcut));
        });
    }

    @Test
    public void testPushDynamicShortcut_sizeValidation() {
        setCaller(CALLING_PACKAGE_1, USER_10);

        // Exceed limit
        ShortcutInfo largeShortcut = makeLargeShortcut("large", MAX_SHORTCUT_TOTAL_SIZE_BYTES);
        assertExpectException(IllegalArgumentException.class, "too large", () -> {
            mManager.pushDynamicShortcut(largeShortcut);
        });
    }

    @Test
    public void testSetDynamicShortcuts_multipleShortcuts_sizeValidation() {
        setCaller(CALLING_PACKAGE_1, USER_10);

        ShortcutInfo s1 = makeLargeShortcut("s1", 1024);
        ShortcutInfo s2 = makeLargeShortcut("s2", MAX_SHORTCUT_TOTAL_SIZE_BYTES);
        ShortcutInfo s3 = makeLargeShortcut("s3", 1024);

        // Verification should fail precisely on s2
        assertExpectException(IllegalArgumentException.class, "ID 's2' is too large", () -> {
            mManager.setDynamicShortcuts(list(s1, s2, s3));
        });

        // Test with invalid shortcut at the beginning
        assertExpectException(IllegalArgumentException.class, "ID 's2' is too large", () -> {
            mManager.setDynamicShortcuts(list(s2, s1));
        });

        // Test with invalid shortcut at the end
        assertExpectException(IllegalArgumentException.class, "ID 's2' is too large", () -> {
            mManager.setDynamicShortcuts(list(s1, s2));
        });
    }
}
