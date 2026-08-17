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
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * System-wide catalog detailing the mechanical technique a user actively utilized to attempt an
 * unmanaged data egress.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class TransferAction {
    /** Unspecified action. */
    public static final int ACTION_TYPE_UNSPECIFIED = 0;

    /**
     * Copy and paste action.
     *
     * <p>A {@link DataLeakPreventionEvent} with this action type contains a {@link
     * DataTransferPayload}, accessible via {@link DataLeakPreventionEvent#getPayload()}.
     */
    public static final int ACTION_TYPE_COPY_PASTE = 1;

    /**
     * Screen capture image action.
     *
     * <p>A {@link DataLeakPreventionEvent} with this action type contains a {@link
     * ScreenCaptureImagePayload}, accessible via {@link DataLeakPreventionEvent#getPayload()}.
     */
    public static final int ACTION_TYPE_SCREEN_CAPTURE_IMAGE = 2;

    /**
     * Screen capture video action.
     *
     * <p>A {@link DataLeakPreventionEvent} with this action type contains a {@link
     * ScreenCaptureVideoPayload}, accessible via {@link DataLeakPreventionEvent#getPayload()}.
     */
    public static final int ACTION_TYPE_SCREEN_CAPTURE_VIDEO = 3;

    /**
     * Intent share action.
     *
     * <p>A {@link DataLeakPreventionEvent} with this action type contains a {@link
     * DataTransferPayload}, accessible via {@link DataLeakPreventionEvent#getPayload()}.
     */
    public static final int ACTION_TYPE_INTENT_SHARE = 4;

    /**
     * Intent share result action.
     *
     * <p>A {@link DataLeakPreventionEvent} with this action type contains a {@link
     * DataTransferPayload}, accessible via {@link DataLeakPreventionEvent#getPayload()}.
     */
    public static final int ACTION_TYPE_INTENT_SHARE_RESULT = 5;

    @IntDef(
            prefix = {"ACTION_TYPE_"},
            value = {
                ACTION_TYPE_UNSPECIFIED,
                ACTION_TYPE_COPY_PASTE,
                ACTION_TYPE_SCREEN_CAPTURE_IMAGE,
                ACTION_TYPE_SCREEN_CAPTURE_VIDEO,
                ACTION_TYPE_INTENT_SHARE,
                ACTION_TYPE_INTENT_SHARE_RESULT
            })
    @android.annotation.SuppressLint("PublicTypedef")
    @Retention(RetentionPolicy.SOURCE)
    @Hide
    public @interface ActionType {}

    private final @ActionType int mActionType;

    /** Creates a new {@link TransferAction} with the specified action type. */
    @Hide
    public TransferAction(@ActionType int actionType) {
        mActionType = actionType;
    }

    /** Returns the categorical system mechanism utilized to extract the sensitive data. */
    public @ActionType int getActionType() {
        return mActionType;
    }

    @Override
    public String toString() {
        String typeStr = "UNSPECIFIED";
        if (mActionType == ACTION_TYPE_COPY_PASTE) {
            typeStr = "COPY_PASTE";
        } else if (mActionType == ACTION_TYPE_SCREEN_CAPTURE_IMAGE) {
            typeStr = "SCREEN_CAPTURE_IMAGE";
        } else if (mActionType == ACTION_TYPE_SCREEN_CAPTURE_VIDEO) {
            typeStr = "SCREEN_CAPTURE_VIDEO";
        } else if (mActionType == ACTION_TYPE_INTENT_SHARE) {
            typeStr = "INTENT_SHARE";
        } else if (mActionType == ACTION_TYPE_INTENT_SHARE_RESULT) {
            typeStr = "INTENT_SHARE_RESULT";
        }
        return "TransferAction { " + "actionType = " + typeStr + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        TransferAction that = (TransferAction) o;
        return mActionType == that.mActionType;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mActionType);
    }
}
