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

package android.hardware.input;

import static com.android.hardware.input.Flags.FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.net.Uri;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.Objects;

/**
 * Represents a system action that requires an accompanying URI to execute.
 * <p>
 * Examples include opening a specific file, navigating to a URL, or
 * opening a directory in a file browser.
 */
@FlaggedApi(FLAG_ENABLE_POEM_INPUT_CUSTOMIZATION)
public final class UriSystemAction extends CustomizationAction {

    /**
     * URI System Action type: Open File.
     * <p>
     * Specifies the action to open a file when the peripheral input is triggered.
     */
    public static final int URI_SYSTEM_ACTION_TYPE_OPEN_FILE = 1;

    /**
     * URI System Action type: Open Folder.
     * <p>
     * Specifies the action to launch the system file browser for a specific directory
     * when the peripheral input is triggered.
     */
    public static final int URI_SYSTEM_ACTION_TYPE_OPEN_FOLDER = 2;

    /**
     * URI System Action type: Open URL.
     * <p>
     * Specifies the action to open a web URL when the peripheral input is triggered.
     */
    public static final int URI_SYSTEM_ACTION_TYPE_OPEN_URL = 3;

    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = { "URI_SYSTEM_ACTION_TYPE_" }, value = {
            URI_SYSTEM_ACTION_TYPE_OPEN_FILE,
            URI_SYSTEM_ACTION_TYPE_OPEN_FOLDER,
            URI_SYSTEM_ACTION_TYPE_OPEN_URL
    })
    public @interface UriSystemActionType {}

    @NonNull private final AidlUriSystemAction mAidlAction;

    /**
     * Creates a new {@link UriSystemAction}.
     *
     * @param actionType The type of action to create.
     * @param uri The URI to be opened.
     * @throws IllegalArgumentException if the action type is invalid.
     * @throws NullPointerException if the {@code uri} is null.
     */
    public UriSystemAction(@UriSystemActionType int actionType, @NonNull Uri uri) {
        validateActionType(actionType);

        this.mAidlAction = new AidlUriSystemAction();
        this.mAidlAction.actionType = actionType;
        this.mAidlAction.uri = Objects.requireNonNull(uri, "uri must not be null");
    }

    /**
     * Creates a new {@link UriSystemAction} wrapping the specified AIDL object.
     */
    @Hide
    public UriSystemAction(@NonNull AidlUriSystemAction aidlAction) {
        Objects.requireNonNull(aidlAction, "aidlAction must not be null");
        validateActionType(aidlAction.actionType);

        this.mAidlAction = new AidlUriSystemAction();
        this.mAidlAction.actionType = aidlAction.actionType;
        this.mAidlAction.uri = Objects.requireNonNull(aidlAction.uri, "uri must not be null");
        this.mAidlAction.oemPackageName = aidlAction.oemPackageName;
        this.mAidlAction.oemUid = aidlAction.oemUid;

        if (this.mAidlAction.actionType < URI_SYSTEM_ACTION_TYPE_OPEN_FILE
                || this.mAidlAction.actionType > URI_SYSTEM_ACTION_TYPE_OPEN_URL) {
            throw new IllegalArgumentException("Unsupported UriSystemAction action type: "
                    + this.mAidlAction.actionType);
        }
    }

    /**
     * Gets the system action type associated with this customization.
     */
    @UriSystemActionType
    public int getType() {
        return mAidlAction.actionType;
    }

    /**
     * Gets the URI for this system action.
     *
     * @return The target {@link Uri}.
     */
    @NonNull
    public Uri getUri() {
        return mAidlAction.uri;
    }

    /**
     * Gets a defensive copy of the underlying AIDL parcelable data object.
     * TODO(b/503220746):  Rename getAidlAppAction/SystemAction/UriSystemAction to
     * `getAidl()` for consistency.
     */
    @Hide
    @NonNull
    public AidlUriSystemAction getAidlUriSystemAction() {
        AidlUriSystemAction copy = new AidlUriSystemAction();
        copy.actionType = mAidlAction.actionType;
        copy.uri = mAidlAction.uri;
        copy.oemPackageName = mAidlAction.oemPackageName;
        copy.oemUid = mAidlAction.oemUid;
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        UriSystemAction that = (UriSystemAction) o;
        // AidlUriSystemAction contains internal system server tracking metadata (oemPackageName
        // and oemUid). Since these fields are not part of the public API and track internal state
        // including them in equals will violate value object equality semantics for the public Api.
        return mAidlAction.actionType == that.mAidlAction.actionType
                && Objects.equals(mAidlAction.uri, that.mAidlAction.uri);
    }

    @Override
    public int hashCode() {
        // AidlUriSystemAction contains internal system server tracking metadata (oemPackageName
        // and oemUid). Since these fields are not part of the public API and track internal state
        // including them in hash will violate value object equality semantics for the public Api.
        return Objects.hash(mAidlAction.actionType, mAidlAction.uri);
    }

    private void validateActionType(@UriSystemActionType int actionType) {
        switch (actionType) {
            case URI_SYSTEM_ACTION_TYPE_OPEN_FILE,
                 URI_SYSTEM_ACTION_TYPE_OPEN_FOLDER,
                 URI_SYSTEM_ACTION_TYPE_OPEN_URL -> { }
            default ->
                throw new IllegalArgumentException("Invalid UriSystemAction type: " + actionType);
        }
    }
}
