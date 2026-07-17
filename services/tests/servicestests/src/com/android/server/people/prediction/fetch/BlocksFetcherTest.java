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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;

import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.location.CountryDetector;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.BlockedNumberContract.BlockedNumbers;
import android.provider.BlockedNumberContract;
import android.test.mock.MockContentProvider;
import android.test.mock.MockContentResolver;
import android.test.mock.MockContext;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import androidx.test.runner.AndroidJUnit4;

@RunWith(AndroidJUnit4.class)
public class BlocksFetcherTest {

    private TestContext mContext;
    private BlocksFetcher mBlocksFetcher;
    private RequestContext mRequestContext;
    private MockContentResolver mMockContentResolver;
    private TestBlocksProvider mTestBlocksProvider;

    private static class TestContext extends MockContext {
        private final MockContentResolver mResolver;

        TestContext(MockContentResolver resolver) {
            mResolver = resolver;
        }

        @Override
        public ContentResolver getContentResolver() {
            return mResolver;
        }

        @Override
        public String getPackageName() {
            return "com.android.server.people.prediction.fetch.test";
        }

        @Override
        public Context createContextAsUser(UserHandle user, int flags) {
            return this;
        }

        @Override
        public String getSystemServiceName(Class<?> serviceClass) {
            if (serviceClass == CountryDetector.class) {
                return Context.COUNTRY_DETECTOR;
            }
            return null;
        }

        @Override
        public Object getSystemService(String name) {
            return null;
        }

        private int mPermissionStatus = PackageManager.PERMISSION_GRANTED;

        void setPermissionStatus(int status) {
            mPermissionStatus = status;
        }

        @Override
        public int checkCallingOrSelfPermission(String permission) {
            return mPermissionStatus;
        }
    }

    private static class TestBlocksProvider extends MockContentProvider {
        private final Map<Uri, Cursor> mCursors = new HashMap<>();

        void setCursor(Uri uri, Cursor cursor) {
            mCursors.put(uri, cursor);
        }

        @Override
        public Cursor query(
                Uri uri,
                String[] projection,
                String selection,
                String[] selectionArgs,
                String sortOrder) {
            return mCursors.getOrDefault(uri, new MatrixCursor(new String[] {}));
        }

        @Override
        public Bundle call(String method, String arg, Bundle extras) {
            if ("can_current_user_block_numbers".equals(method)) {
                Bundle bundle = new Bundle();
                bundle.putBoolean("can_block", true);
                return bundle;
            }
            return null;
        }
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mMockContentResolver = new MockContentResolver();
        mContext = new TestContext(mMockContentResolver);

        mBlocksFetcher = BlocksFetcher.getInstance();

        mRequestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.now(),
                        Collections.singleton(FeatureId.FEATURE_BLOCKS_IS_PHONE_BLOCKED));

        mTestBlocksProvider = new TestBlocksProvider();
        mMockContentResolver.addProvider(
                BlockedNumbers.CONTENT_URI.getAuthority(), mTestBlocksProvider);
    }

    @Test
    public void testFetchAll_returnsNotNull() {
        assertNotNull(mBlocksFetcher.fetchAll(mRequestContext));
    }

    @Test
    public void testFetchAll_withBlockedNumbers() {
        MatrixCursor cursor =
                new MatrixCursor(
                        new String[] {
                            BlockedNumbers.COLUMN_ORIGINAL_NUMBER, BlockedNumbers.COLUMN_E164_NUMBER
                        });
        cursor.addRow(new Object[] {"+11234567890", "+11234567890"});
        cursor.addRow(new Object[] {"+10987654321", null});

        mTestBlocksProvider.setCursor(BlockedNumbers.CONTENT_URI, cursor);

        EntityStore.Builder builder = mBlocksFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());
        assertEquals(2, entities.size());

        Set<EntityId> entityIds =
                entities.stream().map(e -> e.getCore().build().getId()).collect(Collectors.toSet());

        assertTrue(entityIds.contains(EntityId.phoneNumber("+11234567890")));
        assertTrue(entityIds.contains(EntityId.phoneNumber("+10987654321")));
    }

    @Test
    public void testFetchSpecific_withBlockedNumbers() {
        MatrixCursor cursor =
                new MatrixCursor(
                        new String[] {
                            BlockedNumbers.COLUMN_ORIGINAL_NUMBER, BlockedNumbers.COLUMN_E164_NUMBER
                        });
        cursor.addRow(new Object[] {"1234567890", "+11234567890"});

        mTestBlocksProvider.setCursor(BlockedNumbers.CONTENT_URI, cursor);

        EntityId targetId = EntityId.phoneNumber("+11234567890");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mBlocksFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());
        assertEquals(1, entities.size());

        assertEquals(targetId, entities.get(0).getCore().build().getId());

        Feature feature = entities.get(0).getFeature(FeatureId.FEATURE_BLOCKS_IS_PHONE_BLOCKED);
        assertNotNull(feature);
        assertEquals(Feature.KIND_BOOLEAN, feature.getKind());
        assertFalse(feature.getBooleanValues().isEmpty());
        assertTrue(feature.getBooleanValues().get(0));
    }

    @Test
    public void testFetchAll_ignoredIfFeatureNotRequested() {
        RequestContext emptyContext =
                new RequestContext(mContext, mContext, Instant.now(), Collections.emptySet());

        MatrixCursor cursor =
                new MatrixCursor(new String[] {BlockedNumbers.COLUMN_ORIGINAL_NUMBER});
        cursor.addRow(new Object[] {"1234567890"});
        mTestBlocksProvider.setCursor(BlockedNumbers.CONTENT_URI, cursor);

        EntityStore.Builder builder = mBlocksFetcher.fetchAll(emptyContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchSpecific_emptyTargets() {
        EntityStore.Builder builder =
                mBlocksFetcher.fetchSpecific(mRequestContext, Collections.emptySet());
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchAll_permissionDenied() {
        mContext.setPermissionStatus(PackageManager.PERMISSION_DENIED);

        EntityStore.Builder builder = mBlocksFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchSpecific_permissionDenied() {
        mContext.setPermissionStatus(PackageManager.PERMISSION_DENIED);

        EntityId targetId = EntityId.phoneNumber("+11234567890");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mBlocksFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }
}
