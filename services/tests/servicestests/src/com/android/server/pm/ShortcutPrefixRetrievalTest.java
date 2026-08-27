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

import static com.android.server.pm.shortcutmanagertest.ShortcutManagerTestUtils.assertWith;
import static com.android.server.pm.shortcutmanagertest.ShortcutManagerTestUtils.list;

import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.content.pm.LauncherApps.ShortcutQuery;
import android.content.pm.ShortcutInfo;
import android.platform.test.annotations.Presubmit;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link android.content.pm.LauncherApps.ShortcutQuery#setPrefix(String)}
 *
 * atest -c com.android.server.pm.ShortcutPrefixRetrievalTest
 */
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ShortcutPrefixRetrievalTest extends BaseShortcutManagerTest {

    protected ShortcutInfo makeShortcut(String id, String shortLabel) {
        return makeShortcut(id, shortLabel, /* activity =*/ null, /* icon =*/ null,
                makeIntent(Intent.ACTION_VIEW, ShortcutActivity.class), /* rank =*/ 0);
    }

    @Test
    public void testGetShortcuts_withPrefix() {
        runWithCaller(CALLING_PACKAGE_1, USER_10, () -> {
            assertTrue(mManager.setDynamicShortcuts(list(
                    makeShortcut("s1", "New Alarm"),
                    makeShortcut("s2", "Alarm Clock"),
                    makeShortcut("s3", "Another")
            )));
        });

        runWithCaller(LAUNCHER_1, USER_10, () -> {
            // Existing tests
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("ala"), HANDLE_USER_10))
                    .haveIds("s1", "s2");

            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("new"), HANDLE_USER_10))
                    .haveIds("s1");

            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("clock"), HANDLE_USER_10))
                    .haveIds("s2");

            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("a"), HANDLE_USER_10))
                    .haveIds("s1", "s2", "s3");

            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("notfound"), HANDLE_USER_10))
                    .isEmpty();

            // Edge case: Null prefix returns all
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix(null), HANDLE_USER_10))
                    .haveIds("s1", "s2", "s3");

            // Edge case: Empty prefix returns all
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix(""), HANDLE_USER_10))
                    .haveIds("s1", "s2", "s3");

            // Edge case: Case insensitivity
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("ALA"), HANDLE_USER_10))
                    .haveIds("s1", "s2");

            // Edge case: Prefix must match start of word, not middle
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("lock"), HANDLE_USER_10))
                    .isEmpty();
        });
    }

    @Test
    public void testGetShortcuts_withPrefix_CJK() {
        runWithCaller(CALLING_PACKAGE_1, USER_10, () -> {
            assertTrue(mManager.setDynamicShortcuts(list(
                    makeShortcut("s1", "你好世界"), // Hello World in Chinese
                    makeShortcut("s2", "こんにちは世界"), // Hello World in Japanese
                    makeShortcut("s3", "안녕하세요"), // Hello in Korean
                    makeShortcut("s4", "스크린샷") // Screenshot in Korean
            )));
        });

        runWithCaller(LAUNCHER_1, USER_10, () -> {
            // Chinese: Match start of string
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("你"), HANDLE_USER_10))
                    .haveIds("s1");

            // Chinese: Match word boundary found by BreakIterator
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("世界"), HANDLE_USER_10))
                    .haveIds("s1", "s2");

            // Japanese: Match start of string
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("こん"), HANDLE_USER_10))
                    .haveIds("s2");

            // Korean: Match start of string
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("안녕"), HANDLE_USER_10))
                    .haveIds("s3");

            // Korean: Match standalone consonant 'ㅅ' (Choseong search)
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("ㅅ"), HANDLE_USER_10))
                    .haveIds("s4");

            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("ㅇ"), HANDLE_USER_10))
                    .haveIds("s3");
        });
    }

    @Test
    public void testGetShortcuts_withPrefix_accents() {
        runWithCaller(CALLING_PACKAGE_1, USER_10, () -> {
            assertTrue(mManager.setDynamicShortcuts(list(
                    makeShortcut("s1", "Café"),
                    makeShortcut("s2", "Resume")
            )));
        });

        runWithCaller(LAUNCHER_1, USER_10, () -> {
            // Match ignoring accents
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("cafe"), HANDLE_USER_10))
                    .haveIds("s1");

            // Match case insensitive and accent insensitive
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("CAFE"), HANDLE_USER_10))
                    .haveIds("s1");
        });
    }

    @Test
    public void testGetShortcuts_withPrefix_Arabic() {
        runWithCaller(CALLING_PACKAGE_1, USER_10, () -> {
            assertTrue(mManager.setDynamicShortcuts(list(
                    makeShortcut("s1", "كتاب"),
                    makeShortcut("s2", "كِتَاب")
            )));
        });

        runWithCaller(LAUNCHER_1, USER_10, () -> {
            // Match start of string
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("ك"), HANDLE_USER_10))
                    .haveIds("s1", "s2");

            // Match with prefix containing diacritics against target with diacritics
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("كِ"), HANDLE_USER_10))
                    .haveIds("s1", "s2");

            // Match with prefix WITHOUT diacritics against target WITH diacritics
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC)
                    .setPrefix("كت"), HANDLE_USER_10))
                    .haveIds("s1", "s2");
        });
    }

    @Test
    public void testGetShortcuts_withPrefix_keyFieldsOnly() {
        runWithCaller(CALLING_PACKAGE_1, USER_10, () -> {
            assertTrue(mManager.setDynamicShortcuts(list(
                    makeShortcut("s1", "New Alarm"),
                    makeShortcut("s2", "Alarm Clock"),
                    makeShortcut("s3", "Another")
            )));
        });

        runWithCaller(LAUNCHER_1, USER_10, () -> {
            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
                    .setPrefix("new"), HANDLE_USER_10))
                    .haveIds("s1")
                    .areAllWithKeyFieldsOnly();

            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
                    .setPrefix("ala"), HANDLE_USER_10))
                    .haveIds("s1", "s2")
                    .areAllWithKeyFieldsOnly();

            assertWith(mLauncherApps.getShortcuts(new ShortcutQuery()
                    .setPackage(CALLING_PACKAGE_1)
                    .setQueryFlags(ShortcutQuery.FLAG_MATCH_DYNAMIC
                            | ShortcutQuery.FLAG_GET_KEY_FIELDS_ONLY)
                    .setPrefix("none"), HANDLE_USER_10))
                    .isEmpty();
        });
    }
}
