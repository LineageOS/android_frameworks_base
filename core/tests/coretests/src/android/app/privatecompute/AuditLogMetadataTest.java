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

import android.os.Parcel;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AuditLogMetadataTest {

    @Test
    public void testParceling_AuditLogMetadata() {
        AuditLogMetadata metadata =
                new AuditLogMetadata.Builder()
                        .setLastAuditTimestampMillis(123456789L)
                        .setDatabaseSizeBytes(987654321L)
                        .build();

        Parcel parcel = Parcel.obtain();
        metadata.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AuditLogMetadata unparceled = AuditLogMetadata.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(123456789L, unparceled.getLastAuditTimestampMillis());
        assertEquals(987654321L, unparceled.getDatabaseSizeBytes());
    }

    @Test
    public void testParceling_AuditLogMetadata_defaults() {
        AuditLogMetadata metadata = new AuditLogMetadata.Builder().build();

        Parcel parcel = Parcel.obtain();
        metadata.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AuditLogMetadata unparceled = AuditLogMetadata.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertEquals(0L, unparceled.getLastAuditTimestampMillis());
        assertEquals(0L, unparceled.getDatabaseSizeBytes());
    }
}
