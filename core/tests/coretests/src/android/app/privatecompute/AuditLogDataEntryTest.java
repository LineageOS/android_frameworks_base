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
import static org.junit.Assert.assertNull;

import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AuditLogDataEntryTest {

    @Test
    public void testParceling_AuditLogDataEntry() {
        AuditLogDataEntry entry =
                new AuditLogDataEntry.Builder()
                        .setEntryType(AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION)
                        .setAuditTimestampMillis(12345L)
                        .setAuditedPackageName("com.test")
                        .setFeature(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE)
                        .setProactiveAssistanceQueryTriggerPackageName("com.trigger.pkg")
                        .setEgressPackageName("dest_y")
                        .setEgressedQuery("query_z")
                        .setResponse("resp")
                        .setPaginationToken("token_123")
                        .build();

        Parcel parcel = Parcel.obtain();
        entry.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AuditLogDataEntry unparceled = AuditLogDataEntry.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION, unparceled.getEntryType());
        assertEquals(12345L, unparceled.getAuditTimestampMillis());
        assertEquals("com.test", unparceled.getAuditedPackageName());
        assertEquals(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE, unparceled.getFeature());
        assertEquals("com.trigger.pkg", unparceled.getProactiveAssistanceQueryTriggerPackageName());
        assertEquals("dest_y", unparceled.getEgressPackageName());
        assertEquals("query_z", unparceled.getEgressedQuery());
        assertEquals("resp", unparceled.getResponse());
        assertEquals("token_123", unparceled.getPaginationToken());
    }

    @Test
    public void testParceling_AuditLogDataEntry_defaults() {
        AuditLogDataEntry entry = new AuditLogDataEntry.Builder().build();

        Parcel parcel = Parcel.obtain();
        entry.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AuditLogDataEntry unparceled = AuditLogDataEntry.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(AuditLogDataEntry.ENTRY_TYPE_UNKNOWN, unparceled.getEntryType());
        assertEquals(0L, unparceled.getAuditTimestampMillis());
        assertNull(unparceled.getAuditedPackageName());
        assertEquals(AuditLogDataEntry.FEATURE_UNSET, unparceled.getFeature());
        assertNull(unparceled.getProactiveAssistanceQueryTriggerPackageName());
        assertNull(unparceled.getEgressPackageName());
        assertNull(unparceled.getEgressedQuery());
        assertNull(unparceled.getResponse());
        assertNull(unparceled.getPaginationToken());
    }
}
