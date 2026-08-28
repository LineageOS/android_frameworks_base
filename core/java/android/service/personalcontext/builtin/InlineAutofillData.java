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

package android.service.personalcontext.builtin;

import static java.util.Objects.requireNonNull;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.UserHandle;
import android.view.autofill.AutofillId;
import android.view.inputmethod.InlineSuggestionsRequest;

/**
 * Data class containing autofill information provided directly to the augmented autofill renderer.
 */
@Hide
public final class InlineAutofillData implements Parcelable {
    private final InlineSuggestionsRequest mInlineSuggestionsRequest;
    private final int mSessionId;
    private final AutofillId mFocusedId;
    private final UserHandle mUserHandle;

    /**
     * Constructs a new {@link InlineAutofillData}.
     *
     * @param inlineSuggestionsRequest the inline suggestions request containing specs for the UI
     * @param sessionId the ID of the autofill session
     * @param focusedId the ID of the focused view node being autofilled
     * @param userHandle the {@link UserHandle} of the user whose autofill session is active
     */
    public InlineAutofillData(
            @NonNull InlineSuggestionsRequest inlineSuggestionsRequest,
            int sessionId,
            @NonNull AutofillId focusedId,
            @NonNull UserHandle userHandle) {
        mInlineSuggestionsRequest = requireNonNull(inlineSuggestionsRequest);
        mSessionId = sessionId;
        mFocusedId = requireNonNull(focusedId);
        mUserHandle = requireNonNull(userHandle);
    }

    private InlineAutofillData(Parcel in) {
        mInlineSuggestionsRequest = in.readTypedObject(InlineSuggestionsRequest.CREATOR);
        mSessionId = in.readInt();
        mFocusedId = in.readTypedObject(AutofillId.CREATOR);
        mUserHandle = in.readTypedObject(UserHandle.CREATOR);
    }

    /**
     * Returns the {@link InlineSuggestionsRequest} associated with this autofill request.
     */
    @NonNull
    public InlineSuggestionsRequest getInlineSuggestionsRequest() {
        return mInlineSuggestionsRequest;
    }

    /**
     * Returns the ID of the autofill session.
     */
    public int getSessionId() {
        return mSessionId;
    }

    /**
     * Returns the {@link AutofillId} of the focused view node.
     */
    @NonNull
    public AutofillId getFocusedId() {
        return mFocusedId;
    }

    /**
     * Returns the {@link UserHandle} associated with this autofill request.
     */
    @NonNull
    public UserHandle getUserHandle() {
        return mUserHandle;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mInlineSuggestionsRequest, flags);
        dest.writeInt(mSessionId);
        dest.writeTypedObject(mFocusedId, flags);
        dest.writeTypedObject(mUserHandle, flags);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Parcelable.Creator<InlineAutofillData> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public InlineAutofillData createFromParcel(Parcel in) {
                    return new InlineAutofillData(in);
                }

                @Override
                public InlineAutofillData[] newArray(int size) {
                    return new InlineAutofillData[size];
                }
            };
}
