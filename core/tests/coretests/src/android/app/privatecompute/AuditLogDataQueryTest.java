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
package android.app.privatecompute;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AuditLogDataQueryTest {

    @Test
    public void testParceling_AuditLogDataQuery() {
        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder()
                        .setAuditedPackageName("com.test")
                        .setFeature(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE)
                        .setMaxNumberOfEntries(20)
                        .setPaginationToken("token_xyz")
                        .build();

        Parcel parcel = Parcel.obtain();
        query.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AuditLogDataQuery unparceled = AuditLogDataQuery.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals("com.test", unparceled.getAuditedPackageName());
        assertTrue(unparceled.hasFeature());
        assertEquals(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE, unparceled.getFeature());
        assertEquals(20, unparceled.getMaxNumberOfEntries());
        assertEquals("token_xyz", unparceled.getPaginationToken());
    }

    @Test
    public void testParceling_AuditLogDataQuery_defaults() {
        AuditLogDataQuery query = new AuditLogDataQuery.Builder().build();

        Parcel parcel = Parcel.obtain();
        query.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AuditLogDataQuery unparceled = AuditLogDataQuery.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertNull(unparceled.getAuditedPackageName());
        assertFalse(unparceled.hasFeature());
        assertThrows(IllegalStateException.class, () -> unparceled.getFeature());
        assertEquals(
                AuditLogDataQuery.DEFAULT_MAX_NUMBER_OF_ENTRIES,
                unparceled.getMaxNumberOfEntries());
        assertNull(unparceled.getPaginationToken());
    }

    @Test
    public void testSetMaxNumberOfEntries_zeroOrNegative_throwsException() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new AuditLogDataQuery.Builder().setMaxNumberOfEntries(0));
        assertThrows(
                IllegalArgumentException.class,
                () -> new AuditLogDataQuery.Builder().setMaxNumberOfEntries(-1));
    }

    @Test
    public void testClearFeature_acceptedAndParceled() {
        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder()
                        .setFeature(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE)
                        .clearFeature()
                        .build();

        Parcel parcel = Parcel.obtain();
        query.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AuditLogDataQuery unparceled = AuditLogDataQuery.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertFalse(unparceled.hasFeature());
        assertThrows(IllegalStateException.class, () -> unparceled.getFeature());
    }

    @Test
    public void testGetFeature_throwsExceptionWhenFeatureNotSet() {
        AuditLogDataQuery query = new AuditLogDataQuery.Builder().build();
        assertThrows(IllegalStateException.class, () -> query.getFeature());

        AuditLogDataQuery queryWithClearedFeature =
                new AuditLogDataQuery.Builder()
                        .setFeature(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE)
                        .clearFeature()
                        .build();
        assertThrows(IllegalStateException.class, () -> queryWithClearedFeature.getFeature());
    }
}
