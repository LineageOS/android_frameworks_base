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

package com.android.systemui.screencapture.record.control.shared.model

import android.net.Uri
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.SysuiTestCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class StatusTest : SysuiTestCase() {

    @Test
    fun parcelAndUnparcel_stopped_isEqual() {
        val original = Status.stopped()
        val parceled = writeAndReadParcel(original)
        assertThat(parceled).isEqualTo(original)
        assertThat(parceled.toString()).isEqualTo("Stopped")
    }

    @Test
    fun parcelAndUnparcel_started_isEqual() {
        val original = Status.started()
        val parceled = writeAndReadParcel(original)
        assertThat(parceled).isEqualTo(original)
        assertThat(parceled.toString()).isEqualTo("Started")
    }

    @Test
    fun parcelAndUnparcel_cancelled_isEqual() {
        val original = Status.cancelled()
        val parceled = writeAndReadParcel(original)
        assertThat(parceled).isEqualTo(original)
        assertThat(parceled.toString()).isEqualTo("Cancelled")
    }

    @Test
    fun parcelAndUnparcel_saved_isEqual() {
        val uri = Uri.parse("content://media/external/video/media/123")
        val original = Status.saved(uri)
        val parceled = writeAndReadParcel(original)
        assertThat(parceled).isEqualTo(original)
        assertThat((parceled as Status.Saved).uri).isEqualTo(uri)
        assertThat(parceled.toString()).isEqualTo("Saved(uri=$uri)")
    }

    @Test
    fun equals_sameBasicStatus_isTrue() {
        assertThat(Status.stopped()).isEqualTo(Status.stopped())
        assertThat(Status.started()).isEqualTo(Status.started())
        assertThat(Status.cancelled()).isEqualTo(Status.cancelled())
    }

    @Test
    fun equals_differentStatus_isFalse() {
        assertThat(Status.stopped()).isNotEqualTo(Status.started())
        assertThat(Status.stopped()).isNotEqualTo(Status.cancelled())
        assertThat(Status.started()).isNotEqualTo(Status.cancelled())
        val uri = Uri.parse("content://media/external/video/media/123")
        assertThat(Status.stopped()).isNotEqualTo(Status.saved(uri))
    }

    @Test
    fun equals_sameSavedUri_isTrue() {
        val uri1 = Uri.parse("content://media/external/video/media/123")
        val uri2 = Uri.parse("content://media/external/video/media/123")
        assertThat(Status.saved(uri1)).isEqualTo(Status.saved(uri2))
    }

    @Test
    fun equals_differentSavedUri_isFalse() {
        val uri1 = Uri.parse("content://media/external/video/media/123")
        val uri2 = Uri.parse("content://media/external/video/media/456")
        assertThat(Status.saved(uri1)).isNotEqualTo(Status.saved(uri2))
    }

    private fun writeAndReadParcel(original: Status): Status {
        val parcel = Parcel.obtain()
        return try {
            original.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            Status.CREATOR.createFromParcel(parcel)
        } finally {
            parcel.recycle()
        }
    }
}
