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

package android.app.admin.dataleakprevention.reporting;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.List;
import java.util.Objects;

/**
 * Audited payload grouping multiple files or string-based components extracted during standard
 * intents, copies, or pastes.
 *
 * <p>This class contains a list of {@link DataTransferItem}s that represent the items transferred
 * in a data transfer event.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class DataTransferPayload implements Payload {
    private final @NonNull List<DataTransferItem> mItems;

    /** Creates a new {@link DataTransferPayload} with the list of transferred items. */
    @Hide
    public DataTransferPayload(@NonNull List<DataTransferItem> items) {
        mItems = List.copyOf(items);
    }

    /**
     * Returns a collection representing each individually identified plaintext or file object
     * involved in the transfer.
     */
    public @NonNull List<DataTransferItem> getItems() {
        return mItems;
    }

    @Override
    public String toString() {
        return "DataTransferPayload { " + "items = " + mItems + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataTransferPayload that = (DataTransferPayload) o;
        return Objects.equals(mItems, that.mItems);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mItems);
    }
}
