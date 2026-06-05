/*
 * Copyright (C) 2025 The Android Open Source Project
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
package android.view.selectiontoolbar;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;

/**
 * A class that contains the information about the new Selection Toolbar session.
 */
@Hide
public final class SelectionToolbarSessionResponse implements Parcelable {
    private final ISelectionToolbarSession mSession;

    public SelectionToolbarSessionResponse(@NonNull ISelectionToolbarSession session) {
        mSession = session;
    }

    private SelectionToolbarSessionResponse(@NonNull Parcel in) {
        mSession = ISelectionToolbarSession.Stub.asInterface(in.readStrongBinder());
    }

    @NonNull
    public ISelectionToolbarSession getSession() {
        return mSession;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeStrongBinder(mSession.asBinder());
    }

    @NonNull
    public static final Creator<SelectionToolbarSessionResponse> CREATOR =
            new Creator<SelectionToolbarSessionResponse>() {
                @Override
                public SelectionToolbarSessionResponse createFromParcel(Parcel in) {
                    return new SelectionToolbarSessionResponse(in);
                }

                @Override
                public SelectionToolbarSessionResponse[] newArray(int size) {
                    return new SelectionToolbarSessionResponse[size];
                }
            };
}
