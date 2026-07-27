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

package android.app.admin.dataleakprevention;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Matcher for transfer actions. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class TransferActionMatcher implements Parcelable {
    // LINT.IfChange

    private final List<TransferAction> mTransferActions;

    /**
     * Creates a {@link TransferActionMatcher}.
     *
     * @param transferActions the list of transfer actions to match, or empty list if any transfer
     *     action is allowed.
     */
    public TransferActionMatcher(@NonNull List<TransferAction> transferActions) {
        mTransferActions = new ArrayList<>(Objects.requireNonNull(transferActions));
    }

    private TransferActionMatcher(Parcel in) {
        List<TransferAction> transferActions = in.createTypedArrayList(TransferAction.CREATOR);
        mTransferActions = transferActions != null ? transferActions : new ArrayList<>();
    }

    /**
     * Returns the list of transfer actions to match, or empty list if any transfer action is
     * allowed.
     *
     * @return the list of transfer actions to match, or empty list if any transfer action is
     *     allowed.
     */
    @NonNull
    public List<TransferAction> getTransferActions() {
        return Collections.unmodifiableList(mTransferActions);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        TransferActionMatcher that = (TransferActionMatcher) o;
        return Objects.equals(mTransferActions, that.mTransferActions);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mTransferActions);
    }

    @Override
    public String toString() {
        return "TransferActionMatcher {mTransferActions=" + mTransferActions + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedList(mTransferActions);
    }

    /**
     * @see Parcelable.Creator
     */
    @NonNull
    public static final Parcelable.Creator<TransferActionMatcher> CREATOR =
            new Parcelable.Creator<TransferActionMatcher>() {
                @Override
                public TransferActionMatcher createFromParcel(Parcel in) {
                    return new TransferActionMatcher(in);
                }

                @Override
                public TransferActionMatcher[] newArray(int size) {
                    return new TransferActionMatcher[size];
                }
            };
    // LINT.ThenChange(//depot/googleplex-android/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
