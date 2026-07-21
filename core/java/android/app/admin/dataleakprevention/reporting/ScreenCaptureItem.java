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
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents a single visible user-interface element drawn by an application during a screen
 * capture attempt.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class ScreenCaptureItem {

    /** Element type unspecified. */
    public static final int ELEMENT_TYPE_UNSPECIFIED = 0;

    /** App window. */
    public static final int ELEMENT_TYPE_APP_WINDOW = 1;

    @IntDef(
            prefix = {"ELEMENT_TYPE_"},
            value = {ELEMENT_TYPE_UNSPECIFIED, ELEMENT_TYPE_APP_WINDOW})
    @android.annotation.SuppressLint("PublicTypedef")
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface ElementType {}

    private final @Nullable String mPackageName;
    private final @ElementType int mElementType;
    private final boolean mRedacted;

    private ScreenCaptureItem(@NonNull Builder builder) {
        mPackageName = builder.mPackageName;
        mElementType = builder.mElementType;
        mRedacted = builder.mRedacted;
    }

    /**
     * Returns the package identity of the application responsible for rendering this specific
     * screen surface.
     */
    public @Nullable String getPackageName() {
        return mPackageName;
    }

    /** Returns the specific class of view block (e.g. Activity window) representing the surface. */
    public @ElementType int getElementType() {
        return mElementType;
    }

    /** Returns true if the item was redacted. */
    public boolean isRedacted() {
        return mRedacted;
    }

    @Override
    public String toString() {
        String typeStr = "UNKNOWN";
        if (mElementType == ELEMENT_TYPE_UNSPECIFIED) {
            typeStr = "UNSPECIFIED";
        } else if (mElementType == ELEMENT_TYPE_APP_WINDOW) {
            typeStr = "APP_WINDOW";
        }
        return "ScreenCaptureItem { "
                + "packageName = "
                + mPackageName
                + ", elementType = "
                + typeStr
                + ", redacted = "
                + mRedacted
                + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        ScreenCaptureItem that = (ScreenCaptureItem) o;
        return Objects.equals(mPackageName, that.mPackageName)
                && mElementType == that.mElementType
                && mRedacted == that.mRedacted;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, mElementType, mRedacted);
    }

    /** Builder for {@link ScreenCaptureItem}. */
    @Hide
    public static final class Builder {
        private @Nullable String mPackageName;
        private @ElementType int mElementType = ELEMENT_TYPE_UNSPECIFIED;
        private boolean mRedacted;

        /** Sets the package name. */
        public @NonNull Builder setPackageName(@Nullable String pkg) {
            mPackageName = pkg;
            return this;
        }

        /** Sets the element type. */
        public @NonNull Builder setElementType(@ElementType int type) {
            mElementType = type;
            return this;
        }

        /** Sets whether it was redacted. */
        public @NonNull Builder setRedacted(boolean redacted) {
            mRedacted = redacted;
            return this;
        }

        /** Builds the ScreenCaptureItem. */
        public @NonNull ScreenCaptureItem build() {
            if (mElementType == ELEMENT_TYPE_UNSPECIFIED) {
                throw new IllegalArgumentException("Element type must be set");
            }
            return new ScreenCaptureItem(this);
        }
    }
}
