/*
 * Copyright 2026 The Android Open Source Project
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

package android.service.personalcontext.insight.destination;

import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.os.Parcel;
import android.service.personalcontext.insight.ContextInsight;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Sentinel interface for destination specifications.
 *
 * Subclasses for this interface describe how to build a conforming {@link ContextInsight} for a
 * given {@link ContextDestination}.
 *
 * @see android.service.personalcontext.understander.ContextUnderstanderService#onUnderstand
 */
@Hide
public abstract class DestinationSpec {
    // TODO(b/516534291): Make this public.

    /** Enumeration of destination spec types. */
    @Hide
    @IntDef(
            prefix = {"DESTINATION_SPEC_TYPE_"},
            value = {
                    DESTINATION_SPEC_TYPE_UNKNOWN,
                    DESTINATION_SPEC_TYPE_LEGACY_RENDER_TOKEN,
                    DESTINATION_SPEC_TYPE_LEGACY_CATCH_ALL,
                    DESTINATION_SPEC_TYPE_CATCH_ALL,
                    DESTINATION_SPEC_TYPE_NOTIFICATION,
            })
    @Retention(RetentionPolicy.SOURCE)
    public @interface DestinationSpecType {}

    static final int DESTINATION_SPEC_TYPE_UNKNOWN = -1;
    static final int DESTINATION_SPEC_TYPE_LEGACY_RENDER_TOKEN = 1;
    static final int DESTINATION_SPEC_TYPE_LEGACY_CATCH_ALL = 2;
    static final int DESTINATION_SPEC_TYPE_CATCH_ALL = 3;
    static final int DESTINATION_SPEC_TYPE_NOTIFICATION = 4;

    private final int mType;

    /** Constructor for use by subclasses. */
    DestinationSpec(@DestinationSpecType int type) {
        mType = type;
    }

    /**
     * Validates a {@link ContextInsight} against this {@link DestinationSpec}.
     *
     * <p>Understanders can call this method before returning an insight to help make sure that the
     * insight is well-formed and has all required fields for this destination.
     *
     * <p>Implementations of this method are subject to change between versions of Android.
     *
     * @return {@code true} if the insight is valid for this kind of destination.
     */
    public abstract boolean validate(@NonNull ContextInsight insight);

    /** Writes data to a parcel to be able to reconstruct a {@link DestinationSpec}. */
    void writeToParcel(@NonNull Parcel dest) {
        dest.writeInt(mType);
    }

    /** Reads data from a parcel and reconstructs a {@link DestinationSpec}. */
    @NonNull
    static DestinationSpec readFromParcel(Parcel src) {
        return switch (src.readInt()) {
            case DESTINATION_SPEC_TYPE_LEGACY_RENDER_TOKEN ->
                    LegacyRenderTokenDestinationSpec.INSTANCE;
            case DESTINATION_SPEC_TYPE_LEGACY_CATCH_ALL ->
                    LegacyCatchAllDestinationSpec.INSTANCE;
            case DESTINATION_SPEC_TYPE_CATCH_ALL ->
                    CatchAllDestinationSpec.INSTANCE;
            case DESTINATION_SPEC_TYPE_NOTIFICATION ->
                    NotificationDestinationSpec.INSTANCE;
            default -> UnknownDestinationSpec.INSTANCE;
        };
    }
}
