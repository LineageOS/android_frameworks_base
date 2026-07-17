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

package com.android.server.people.prediction.fetch;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.Context;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShareTargetId;
import android.content.pm.ShortcutId;
import android.content.pm.ShortcutInfo;
import android.content.pm.UserPackage;
import android.os.UserHandle;
import android.os.UserManager;
import android.testing.TestableContext;
import android.util.ArraySet;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

@RunWith(AndroidJUnit4.class)
public class ShortcutFetcherTest {

    @Rule
    public final TestableContext mContext =
            spy(new TestableContext(InstrumentationRegistry.getTargetContext()));

    @Mock private LauncherApps mMockLauncherApps;
    @Mock private UserManager mMockUserManager;

    private ShortcutFetcher mShortcutFetcher;
    private RequestContext mRequestContext;
    private static final String TEST_PKG = "com.example.app";

    private static class TestContext extends android.test.mock.MockContext {
        private final String mPackageName;

        TestContext(String packageName) {
            mPackageName = packageName;
        }

        @Override
        public String getPackageName() {
            return mPackageName;
        }
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        // Use TestableContext to add mock system services
        mContext.addMockSystemService(LauncherApps.class, mMockLauncherApps);
        mContext.addMockSystemService(UserManager.class, mMockUserManager);

        when(mMockUserManager.isUserUnlocked(any(UserHandle.class))).thenReturn(true);
        when(mMockUserManager.isUserRunning(any(UserHandle.class))).thenReturn(true);
        when(mMockUserManager.isQuietModeEnabled(any(UserHandle.class))).thenReturn(false);

        doReturn(PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission("android.permission.ACCESS_SHORTCUTS");

        doReturn(Collections.singletonList(UserHandle.of(0)))
                .when(mMockUserManager)
                .getUserProfiles();

        // Mock user status to pass canQueryShortcuts
        when(mMockUserManager.isUserUnlocked(any(UserHandle.class))).thenReturn(true);
        when(mMockUserManager.isUserRunning(any(UserHandle.class))).thenReturn(true);
        when(mMockUserManager.isQuietModeEnabled(any(UserHandle.class))).thenReturn(false);

        doReturn(UserHandle.of(0)).when(mContext).getUser();

        // Mock getPackageName for namespaced IDs
        doReturn(TEST_PKG).when(mContext).getPackageName();

        mShortcutFetcher = ShortcutFetcher.getInstance();

        // Request all shortcut features
        Set<Integer> requiredFeatures = new ArraySet<>();
        requiredFeatures.add(FeatureId.FEATURE_SHORTCUT_LABEL);
        requiredFeatures.add(FeatureId.FEATURE_SHORTCUT_RANK);
        requiredFeatures.add(FeatureId.FEATURE_SHORTCUT_IS_PINNED);
        requiredFeatures.add(FeatureId.FEATURE_SHORTCUT_LAST_CHANGE_TIME_MILLIS);
        requiredFeatures.add(FeatureId.FEATURE_SHORTCUT_IS_SHARE_TARGET);

        mRequestContext = new RequestContext(mContext, mContext, Instant.now(), requiredFeatures);
    }

    @Test
    public void testFetchAll_returnsNotNull() {
        when(mMockLauncherApps.getShortcuts(any(), any())).thenReturn(Collections.emptyList());
        assertNotNull(mShortcutFetcher.fetchAll(mRequestContext));
    }

    @Test
    public void testFetchAll_withData() {
        // Add category to make it a share target
        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "shortcut_1")
                        .setShortLabel("Shortcut Label")
                        .setRank(5)
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        List<ShortcutInfo> shortcuts = Collections.singletonList(shortcut);
        when(mMockLauncherApps.getShortcuts(any(), any())).thenReturn(shortcuts);

        EntityStore.Builder builder = mShortcutFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        UserPackage userPackage = UserPackage.of(0, TEST_PKG);
        ShortcutId shortcutId = new ShortcutId(userPackage, "shortcut_1");
        EntityId expectedId = EntityId.shortcutId(shortcutId);

        EntityInternal entity =
                entities.stream()
                        .filter(e -> e.getCore().build().getId().equals(expectedId))
                        .findFirst()
                        .orElse(null);
        assertNotNull(entity);
        assertEquals(expectedId, entity.getCore().build().getId());

        // Verify feature values
        Feature labelFeature = entity.getFeature(FeatureId.FEATURE_SHORTCUT_LABEL);
        assertNotNull(labelFeature);
        assertEquals("Shortcut Label", labelFeature.getStringValues().get(0));

        Feature rankFeature = entity.getFeature(FeatureId.FEATURE_SHORTCUT_RANK);
        assertNotNull(rankFeature);
        assertThat(rankFeature.getDoubleValues()).containsExactly(5.0);

        // isPinned should be missing because it is false and we don't add false anymore
        Feature isPinnedFeature = entity.getFeature(FeatureId.FEATURE_SHORTCUT_IS_PINNED);
        assertTrue(isPinnedFeature == null || isPinnedFeature.getBooleanValues().isEmpty());

        Feature isShareTargetFeature =
                entity.getFeature(FeatureId.FEATURE_SHORTCUT_IS_SHARE_TARGET);
        assertNotNull(isShareTargetFeature);
        assertFalse(isShareTargetFeature.getBooleanValues().isEmpty());
        assertTrue(isShareTargetFeature.getBooleanValues().get(0));
    }

    @Test
    public void testFetchAll_ignoredIfFeaturesNotRequested() {
        RequestContext emptyContext =
                new RequestContext(mContext, mContext, Instant.now(), Collections.emptySet());

        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "shortcut_1")
                        .setShortLabel("Shortcut Label")
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        List<ShortcutInfo> shortcuts = Collections.singletonList(shortcut);
        when(mMockLauncherApps.getShortcuts(any(), any())).thenReturn(shortcuts);

        EntityStore.Builder builder = mShortcutFetcher.fetchAll(emptyContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        EntityInternal entity = entities.get(0);

        assertEquals(0, entity.getFeatures().size());
    }

    @Test
    public void testFetchSpecific_withData() {
        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "shortcut_1")
                        .setShortLabel("Shortcut Label")
                        .setRank(5)
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        List<ShortcutInfo> shortcuts = Collections.singletonList(shortcut);
        when(mMockLauncherApps.getShortcuts(any(), any())).thenReturn(shortcuts);

        UserPackage userPackage = UserPackage.of(0, TEST_PKG);
        ShortcutId shortcutId = new ShortcutId(userPackage, "shortcut_1");
        EntityId targetId = EntityId.shortcutId(shortcutId);
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mShortcutFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        EntityInternal entity =
                entities.stream()
                        .filter(e -> e.getCore().build().getId().equals(targetId))
                        .findFirst()
                        .orElse(null);
        assertNotNull(entity);
        assertEquals(targetId, entity.getCore().build().getId());

        Feature labelFeature = entity.getFeature(FeatureId.FEATURE_SHORTCUT_LABEL);
        assertNotNull(labelFeature);
        assertEquals("Shortcut Label", labelFeature.getStringValues().get(0));

        Feature rankFeature = entity.getFeature(FeatureId.FEATURE_SHORTCUT_RANK);
        assertNotNull(rankFeature);
        assertThat(rankFeature.getDoubleValues()).containsExactly(5.0);
    }

    @Test
    public void testFetchSpecific_withShareTargetData() {
        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "shortcut_1")
                        .setShortLabel("Shortcut Label")
                        .setRank(5)
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        List<ShortcutInfo> shortcuts = Collections.singletonList(shortcut);
        when(mMockLauncherApps.getShortcuts(any(), any())).thenReturn(shortcuts);

        UserPackage userPackage = UserPackage.of(0, TEST_PKG);
        ShareTargetId shareTargetId =
                new ShareTargetId(userPackage, "dummyClassName", "shortcut_1");
        EntityId targetId = EntityId.shareTargetId(shareTargetId);
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mShortcutFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        ShortcutId expectedShortcutId = new ShortcutId(userPackage, "shortcut_1");
        EntityId expectedEntityId = EntityId.shortcutId(expectedShortcutId);

        EntityInternal entity =
                entities.stream()
                        .filter(e -> e.getCore().build().getId().equals(expectedEntityId))
                        .findFirst()
                        .orElse(null);
        assertNotNull(entity);
        assertEquals(expectedEntityId, entity.getCore().build().getId());
    }

    @Test
    public void testFetchSpecific_emptyTargets() {
        EntityStore.Builder builder =
                mShortcutFetcher.fetchSpecific(mRequestContext, Collections.emptySet());
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchAll_permissionDenied() {
        doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission("android.permission.ACCESS_SHORTCUTS");

        EntityStore.Builder builder = mShortcutFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchSpecific_permissionDenied_accessShortcuts() {
        doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission("android.permission.ACCESS_SHORTCUTS");

        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "shortcut_1")
                        .setShortLabel("Shortcut Label")
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();
        List<ShortcutInfo> shortcuts = Collections.singletonList(shortcut);
        when(mMockLauncherApps.getShortcuts(any(), any())).thenReturn(shortcuts);

        UserPackage userPackage = UserPackage.of(0, TEST_PKG);
        ShortcutId shortcutId = new ShortcutId(userPackage, "shortcut_1");
        EntityId targetId = EntityId.shortcutId(shortcutId);
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mShortcutFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchSpecific_permissionDenied_interactAcrossUsers() {
        doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mContext)
                .checkCallingOrSelfPermission("android.permission.ACCESS_SHORTCUTS");
        doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mContext)
                .checkCallingOrSelfPermission(
                        eq(android.Manifest.permission.INTERACT_ACROSS_USERS));

        UserHandle user0 = UserHandle.of(0);
        UserHandle user1 = UserHandle.of(1);
        doReturn(List.of(user0, user1)).when(mMockUserManager).getUserProfiles();

        String pkg0 = "com.example.app0";
        Context testContext1 = new TestContext(pkg0);
        ShortcutInfo shortcut1 =
                new ShortcutInfo.Builder(testContext1, "shortcut_1")
                        .setShortLabel("Label 1")
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();
        when(mMockLauncherApps.getShortcuts(any(), eq(user1))).thenReturn(List.of(shortcut1));

        UserPackage userPackage1 = UserPackage.of(1, pkg0); // Target user is 1
        ShortcutId shortcutId1 = new ShortcutId(userPackage1, "shortcut_1");
        EntityId targetId1 = EntityId.shortcutId(shortcutId1);
        Set<EntityId> targets1 = Set.of(targetId1);

        EntityStore.Builder builder = mShortcutFetcher.fetchSpecific(mRequestContext, targets1);
        assertNotNull(builder);
        assertEquals(0, builder.build().getEntitiesStream().count());
    }

    @Test
    public void testFetchAll_multiplePackagesAndUsers() {
        UserHandle user0 = UserHandle.of(0);
        UserHandle user1 = UserHandle.of(1);
        doReturn(List.of(user0, user1)).when(mMockUserManager).getUserProfiles();

        String pkg0 = "com.example.app0";
        String pkg1 = "com.example.app1";

        Context testContext0 = new TestContext(pkg0);
        ShortcutInfo shortcut0 =
                new ShortcutInfo.Builder(testContext0, "shortcut_0")
                        .setShortLabel("Label 0")
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        Context testContext1 = new TestContext(pkg1);
        ShortcutInfo shortcut1 =
                new ShortcutInfo.Builder(testContext1, "shortcut_1")
                        .setShortLabel("Label 1")
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        // Mock for user 0
        when(mMockLauncherApps.getShortcuts(any(), eq(user0))).thenReturn(List.of(shortcut0));
        // Mock for user 1
        when(mMockLauncherApps.getShortcuts(any(), eq(user1))).thenReturn(List.of(shortcut1));

        EntityStore.Builder builder = mShortcutFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();

        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        // Expect 1 because cross-user support is disabled.
        assertEquals(1, entities.size());
    }

    @Test
    public void testFetchSpecific_multiplePackagesAndUsers() {
        UserHandle user0 = UserHandle.of(0);
        UserHandle user1 = UserHandle.of(1);
        doReturn(List.of(user0, user1)).when(mMockUserManager).getUserProfiles();

        String pkg0 = "com.example.app0";
        String pkg1 = "com.example.app1";

        Context testContext0 = new TestContext(pkg0);
        ShortcutInfo shortcut0 =
                new ShortcutInfo.Builder(testContext0, "shortcut_0")
                        .setShortLabel("Label 0")
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        Context testContext1 = new TestContext(pkg1);
        ShortcutInfo shortcut1 =
                new ShortcutInfo.Builder(testContext1, "shortcut_1")
                        .setShortLabel("Label 1")
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        // Mock for user 0
        when(mMockLauncherApps.getShortcuts(any(), eq(user0))).thenReturn(List.of(shortcut0));
        // Mock for user 1
        when(mMockLauncherApps.getShortcuts(any(), eq(user1))).thenReturn(List.of(shortcut1));

        UserPackage userPackage0 = UserPackage.of(0, pkg0);
        ShortcutId shortcutId0 = new ShortcutId(userPackage0, "shortcut_0");
        EntityId targetId0 = EntityId.shortcutId(shortcutId0);

        UserPackage userPackage1 = UserPackage.of(1, pkg1);
        ShortcutId shortcutId1 = new ShortcutId(userPackage1, "shortcut_1");
        EntityId targetId1 = EntityId.shortcutId(shortcutId1);

        Set<EntityId> targets = Set.of(targetId0, targetId1);

        EntityStore.Builder builder = mShortcutFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);
        EntityStore store = builder.build();

        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        // Expect 1 because cross-user support is disabled.
        assertEquals(1, entities.size());
    }

    @Test
    public void testFetchAll_extractsAllFeatures() {
        // Use the real Builder instead of mocking the data object
        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "shortcut_1")
                        .setShortLabel("Shortcut Label")
                        .setRank(5)
                        .setCategories(Collections.singleton("dummyCategory"))
                        .build();

        when(mMockLauncherApps.getShortcuts(any(), any()))
                .thenReturn(Collections.singletonList(shortcut));

        EntityStore.Builder builder = mShortcutFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertEquals(1, entities.size());

        EntityInternal entity = entities.get(0);

        // Verify all requested features are extracted correctly
        Feature labelFeature = entity.getFeature(FeatureId.FEATURE_SHORTCUT_LABEL);
        assertNotNull(labelFeature);
        assertEquals("Shortcut Label", labelFeature.getStringValues().get(0));

        Feature rankFeature = entity.getFeature(FeatureId.FEATURE_SHORTCUT_RANK);
        assertNotNull(rankFeature);
        assertThat(rankFeature.getDoubleValues()).containsExactly(5.0);

        Feature lastChangeTimeFeature =
                entity.getFeature(FeatureId.FEATURE_SHORTCUT_LAST_CHANGE_TIME_MILLIS);
        assertNotNull(lastChangeTimeFeature);
        assertThat(lastChangeTimeFeature.getLongValues())
                .containsExactly(shortcut.getLastChangedTimestamp());
    }

    @Test
    public void testFetchSpecific_launcherAppsThrowsException() {
        UserPackage userPackage = UserPackage.of(0, TEST_PKG);
        ShortcutId shortcutId = new ShortcutId(userPackage, "shortcut_1");
        EntityId targetId = EntityId.shortcutId(shortcutId);
        Set<EntityId> targets = Collections.singleton(targetId);

        // Simulate an exception being thrown by LauncherApps
        when(mMockLauncherApps.getShortcuts(any(), any()))
                .thenThrow(new IllegalStateException("Test exception"));

        // The fetcher should catch the exception and return an empty builder, not crash
        EntityStore.Builder builder = mShortcutFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchAll_launcherAppsThrowsException() {
        // Simulate an exception being thrown by LauncherApps
        when(mMockLauncherApps.getShortcuts(any(), any()))
                .thenThrow(new IllegalStateException("Test exception"));

        // The fetcher should catch the exception and return an empty builder, not crash
        EntityStore.Builder builder = mShortcutFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchAll_withNonShareTarget() {
        // No categories, so it is NOT a share target
        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "shortcut_non_share")
                        .setShortLabel("Non-Share Shortcut")
                        .build();

        List<ShortcutInfo> shortcuts = Collections.singletonList(shortcut);
        when(mMockLauncherApps.getShortcuts(any(), any())).thenReturn(shortcuts);

        EntityStore.Builder builder = mShortcutFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());
        assertEquals(1, entities.size());

        UserPackage userPackage = UserPackage.of(0, TEST_PKG);
        ShortcutId shortcutId = new ShortcutId(userPackage, "shortcut_non_share");
        EntityId expectedId = EntityId.shortcutId(shortcutId);

        EntityInternal entity = entities.get(0);
        assertEquals(expectedId, entity.getCore().build().getId());

        Feature isShareTargetFeature =
                entity.getFeature(FeatureId.FEATURE_SHORTCUT_IS_SHARE_TARGET);
        assertTrue(
                isShareTargetFeature == null || isShareTargetFeature.getBooleanValues().isEmpty());
    }
}
