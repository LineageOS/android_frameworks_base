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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Audited payload identifying all active on-screen surfaces interacting with a static screenshot
 * intent.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class ScreenCaptureImagePayload implements Payload {
    private final @NonNull List<ScreenCaptureItem> mItems;

    private ScreenCaptureImagePayload(@NonNull Builder builder) {
        mItems = builder.mItems;
    }

    /**
     * Returns an actively drawn inventory of windows that were rendered at the time of the
     * screenshot request.
     */
    public @NonNull List<ScreenCaptureItem> getItems() {
        return mItems;
    }

    @Override
    public String toString() {
        return "ScreenCaptureImagePayload { " + "items = " + mItems + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ScreenCaptureImagePayload that = (ScreenCaptureImagePayload) o;
        return Objects.equals(mItems, that.mItems);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mItems);
    }

    /** Builder for {@link ScreenCaptureImagePayload}. */
    @Hide
    public static final class Builder {
        private List<ScreenCaptureItem> mItems = new ArrayList<>();

        /** Sets the list of screen capture items. */
        public @NonNull Builder setItems(@NonNull List<ScreenCaptureItem> items) {
            mItems = Collections.unmodifiableList(new ArrayList<>(items));
            return this;
        }

        /** Builds the ScreenCaptureImagePayload. */
        public @NonNull ScreenCaptureImagePayload build() {
            return new ScreenCaptureImagePayload(this);
        }
    }
}
