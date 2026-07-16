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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.MatrixCursor;
import android.os.Bundle;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.provider.CallLog.Calls;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CallFetcherTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Mock private Context mContext;
    @Mock private ContentProvider mMockProvider;

    private CallFetcher mCallFetcher;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        ContentResolver wrappedResolver = ContentResolver.wrap(mMockProvider);
        when(mContext.getContentResolver()).thenReturn(wrappedResolver);
        mCallFetcher = CallFetcher.getInstance();
    }

    private MatrixCursor setupCallCursor() {
        String[] columns =
                new String[] {
                    Calls.NUMBER, Calls.DATE, Calls.TYPE, Calls.DURATION,
                };
        MatrixCursor cursor = new MatrixCursor(columns);

        cursor.newRow()
                .add(Calls.NUMBER, "11111")
                .add(Calls.DATE, 1000L)
                .add(Calls.TYPE, Calls.OUTGOING_TYPE)
                .add(Calls.DURATION, 600L);

        cursor.newRow()
                .add(Calls.NUMBER, "11111")
                .add(Calls.DATE, 2000L)
                .add(Calls.TYPE, Calls.INCOMING_TYPE)
                .add(Calls.DURATION, 0L);

        cursor.newRow()
                .add(Calls.NUMBER, "22222")
                .add(Calls.DATE, 3000L)
                .add(Calls.TYPE, Calls.OUTGOING_TYPE)
                .add(Calls.DURATION, 0L);

        cursor.newRow()
                .add(Calls.NUMBER, "33333")
                .add(Calls.DATE, 4000L)
                .add(Calls.TYPE, Calls.INCOMING_TYPE)
                .add(Calls.DURATION, 0L);

        // Add rows for normalization test (using identical strings to be safe)
        cursor.newRow()
                .add(Calls.NUMBER, "+16505551212")
                .add(Calls.DATE, 5000L)
                .add(Calls.TYPE, Calls.OUTGOING_TYPE)
                .add(Calls.DURATION, 0L);

        cursor.newRow()
                .add(Calls.NUMBER, "+16505551212")
                .add(Calls.DATE, 6000L)
                .add(Calls.TYPE, Calls.OUTGOING_TYPE)
                .add(Calls.DURATION, 0L);

        return cursor;
    }

    @Test
    public void testFetchAll_noPermission() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CALL_LOG))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.now(),
                        Set.of(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS));
        EntityStore store = mCallFetcher.fetchAll(requestContext).build();

        assertThat(store.getEntitiesStream().collect(Collectors.toList())).isEmpty();
    }

    @Test
    public void testFetchAll_noRequiredFeatures() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CALL_LOG))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        RequestContext requestContext =
                new RequestContext(mContext, mContext, Instant.now(), Set.of());
        EntityStore store = mCallFetcher.fetchAll(requestContext).build();

        assertThat(store.getEntitiesStream().collect(Collectors.toList())).isEmpty();
    }

    @Test
    public void testFetchAll_success() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CALL_LOG))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        MatrixCursor cursor = setupCallCursor();
        when(mMockProvider.query(eq(Calls.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(cursor);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.ofEpochMilli(10000),
                        Set.of(
                                FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS,
                                FeatureId.FEATURE_CALL_ANSWERED_TIME_MILLIS));

        EntityStore.Builder storeBuilder = mCallFetcher.fetchAll(requestContext);
        assertThat(storeBuilder).isNotNull();

        // Verify Number 1 ("11111")
        EntityId id1 = EntityId.phoneNumber("11111");
        EntityInternal.Builder builder1 = storeBuilder.getEntity(id1);
        assertThat(builder1).isNotNull();
        EntityInternal entity1 = builder1.build();

        Feature dialed1 = entity1.getFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS);
        assertThat(dialed1).isNotNull();
        // The call starts at 1000ms with a duration of 600 seconds.
        // With a sampling interval of 5 minutes (300 seconds), it generates timestamps at:
        // - Start: 1000ms
        // - Start + 300s: 1000 + 300 * 1000 = 301000ms
        // - Start + 600s: 1000 + 600 * 1000 = 601000ms
        assertThat(dialed1.getLongValues()).containsExactly(1000L, 301000L, 601000L).inOrder();

        Feature answered1 = entity1.getFeature(FeatureId.FEATURE_CALL_ANSWERED_TIME_MILLIS);
        assertThat(answered1).isNotNull();
        assertThat(answered1.getLongValues()).containsExactly(2000L);

        // Verify Number 2 ("22222")
        EntityId id2 = EntityId.phoneNumber("22222");
        EntityInternal.Builder builder2 = storeBuilder.getEntity(id2);
        assertThat(builder2).isNotNull();
        EntityInternal entity2 = builder2.build();

        Feature dialed2 = entity2.getFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS);
        assertThat(dialed2).isNotNull();
        assertThat(dialed2.getLongValues()).containsExactly(3000L);

        // Verify Number 3 ("33333")
        EntityId id3 = EntityId.phoneNumber("33333");
        EntityInternal.Builder builder3 = storeBuilder.getEntity(id3);
        assertThat(builder3).isNotNull();
        EntityInternal entity3 = builder3.build();

        Feature answered3 = entity3.getFeature(FeatureId.FEATURE_CALL_ANSWERED_TIME_MILLIS);
        assertThat(answered3).isNotNull();
        assertThat(answered3.getLongValues()).containsExactly(4000L);

        // Verify Normalized and Merged Number ("+16505551212")
        EntityId idNorm = EntityId.phoneNumber("+16505551212");
        EntityInternal.Builder builderNorm = storeBuilder.getEntity(idNorm);
        assertThat(builderNorm).isNotNull();
        EntityInternal entityNorm = builderNorm.build();

        Feature dialedNorm = entityNorm.getFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS);
        assertThat(dialedNorm).isNotNull();
        assertThat(dialedNorm.getLongValues()).containsExactly(5000L, 6000L).inOrder();
    }

    @Test
    public void testFetchSpecific_success() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CALL_LOG))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        MatrixCursor cursor =
                new MatrixCursor(
                        new String[] {Calls.NUMBER, Calls.DATE, Calls.DURATION, Calls.TYPE});
        cursor.newRow()
                .add(Calls.NUMBER, "11111")
                .add(Calls.DATE, 1000L)
                .add(Calls.TYPE, Calls.OUTGOING_TYPE)
                .add(Calls.DURATION, 600L);
        cursor.newRow()
                .add(Calls.NUMBER, "11111")
                .add(Calls.DATE, 2000L)
                .add(Calls.TYPE, Calls.INCOMING_TYPE)
                .add(Calls.DURATION, 0L);
        cursor.newRow()
                .add(Calls.NUMBER, "22222")
                .add(Calls.DATE, 3000L)
                .add(Calls.TYPE, Calls.OUTGOING_TYPE)
                .add(Calls.DURATION, 0L);

        when(mMockProvider.query(eq(Calls.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(cursor);

        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.ofEpochMilli(10000),
                        Set.of(
                                FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS,
                                FeatureId.FEATURE_CALL_ANSWERED_TIME_MILLIS));

        EntityId targetId1 = EntityId.phoneNumber("11111");
        EntityId targetId2 = EntityId.phoneNumber("22222");
        EntityStore.Builder storeBuilder =
                mCallFetcher.fetchSpecific(requestContext, Set.of(targetId1, targetId2));

        assertThat(storeBuilder).isNotNull();

        // Verify Number 1 ("11111")
        EntityInternal.Builder builder1 = storeBuilder.getEntity(targetId1);
        assertThat(builder1).isNotNull();
        EntityInternal entity1 = builder1.build();

        Feature dialed1 = entity1.getFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS);
        assertThat(dialed1).isNotNull();
        // The call starts at 1000ms with a duration of 600 seconds.
        // With a sampling interval of 5 minutes (300 seconds), it generates timestamps at:
        // - Start: 1000ms
        // - Start + 300s: 1000 + 300 * 1000 = 301000ms
        // - Start + 600s: 1000 + 600 * 1000 = 601000ms
        assertThat(dialed1.getLongValues()).containsExactly(1000L, 301000L, 601000L).inOrder();

        Feature answered1 = entity1.getFeature(FeatureId.FEATURE_CALL_ANSWERED_TIME_MILLIS);
        assertThat(answered1).isNotNull();
        assertThat(answered1.getLongValues()).containsExactly(2000L);

        // Verify Number 2 ("22222")
        EntityInternal.Builder builder2 = storeBuilder.getEntity(targetId2);
        assertThat(builder2).isNotNull();
        EntityInternal entity2 = builder2.build();

        Feature dialed2 = entity2.getFeature(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS);
        assertThat(dialed2).isNotNull();
        assertThat(dialed2.getLongValues()).containsExactly(3000L);

        // Verify Number 3 ("33333") is NOT returned
        assertThat(storeBuilder.getEntity(EntityId.phoneNumber("33333"))).isNull();
    }

    @Test
    public void testFetchSpecific_queryParameters() {
        when(mContext.checkCallingPermission(Manifest.permission.READ_CALL_LOG))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        MatrixCursor cursor =
                new MatrixCursor(
                        new String[] {Calls.NUMBER, Calls.DATE, Calls.DURATION, Calls.TYPE});
        cursor.newRow()
                .add(Calls.NUMBER, "11111")
                .add(Calls.DATE, 1000L)
                .add(Calls.TYPE, Calls.OUTGOING_TYPE)
                .add(Calls.DURATION, 0L);

        when(mMockProvider.query(eq(Calls.CONTENT_URI), any(), any(Bundle.class), any()))
                .thenReturn(cursor);

        Instant requestTime = Instant.ofEpochMilli(10000);
        RequestContext requestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        requestTime,
                        Set.of(FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS));

        EntityId targetId = EntityId.phoneNumber("11111");
        mCallFetcher.fetchSpecific(requestContext, Set.of(targetId));

        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);

        verify(mMockProvider).query(eq(Calls.CONTENT_URI), any(), bundleCaptor.capture(), any());

        Bundle bundle = bundleCaptor.getValue();
        String selection = bundle.getString(ContentResolver.QUERY_ARG_SQL_SELECTION);
        String[] selectionArgs =
                bundle.getStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS);

        assertThat(selection).contains(Calls.DATE + " >= ?");
        assertThat(selection).contains(Calls.DATE + " < ?");
        assertThat(selection).contains(Calls.TYPE + " IN (?)");

        long expectedStartTime = 10000 - (30L * 24 * 60 * 60 * 1000);
        assertThat(selectionArgs)
                .asList()
                .containsExactly(
                        String.valueOf(expectedStartTime),
                        "10000",
                        String.valueOf(Calls.OUTGOING_TYPE))
                .inOrder();
    }
}
