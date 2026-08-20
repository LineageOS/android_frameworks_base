/*
 * Copyright 2022 The Android Open Source Project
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

package android.credentials.selection;

import static android.credentials.flags.Flags.FLAG_CONFIGURABLE_SELECTOR_UI_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.TestApi;
import android.content.pm.ParceledListSlice;
import android.credentials.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import com.android.internal.util.AnnotationValidations;

import java.util.ArrayList;
import java.util.List;

/**
 * Per-provider metadata and entries for the get-credential flow.
 */
@TestApi
@FlaggedApi(FLAG_CONFIGURABLE_SELECTOR_UI_ENABLED)
public final class GetCredentialProviderData extends ProviderData implements Parcelable {

    @NonNull private final List<Entry> mCredentialEntries;
    @NonNull private final List<Entry> mActionChips;
    @NonNull private final List<AuthenticationEntry> mAuthenticationEntries;
    @Nullable private final Entry mRemoteEntry;

    // When size-based parceling is enabled, entries are transferred via ParceledListSlice (chunked
    // shared memory) only if their combined serialized size exceeds this threshold, avoiding
    // TransactionTooLargeException for large payloads while keeping the common (small) case cheap.
    // See android.credentials.flags.Flags#sizeBasedParcelingEnabled().
    private static final int PARCELED_LIST_SLICE_SIZE_THRESHOLD_BYTES = 200 * 1024;

    public GetCredentialProviderData(
            @NonNull String providerFlattenedComponentName,
            @NonNull List<Entry> credentialEntries,
            @NonNull List<Entry> actionChips,
            @NonNull List<AuthenticationEntry> authenticationEntries,
            @Nullable Entry remoteEntry) {
        super(providerFlattenedComponentName);
        mCredentialEntries = new ArrayList<>(credentialEntries);
        mActionChips = new ArrayList<>(actionChips);
        mAuthenticationEntries = new ArrayList<>(authenticationEntries);
        mRemoteEntry = remoteEntry;
    }

    /**
     * Converts the instance to a {@link GetCredentialProviderInfo}.
     */
    @Hide
    @NonNull
    public GetCredentialProviderInfo toGetCredentialProviderInfo() {
        return new GetCredentialProviderInfo(
                getProviderFlattenedComponentName(),
                mCredentialEntries,
                mActionChips,
                mAuthenticationEntries,
                mRemoteEntry);
    }

    @NonNull
    public List<Entry> getCredentialEntries() {
        return mCredentialEntries;
    }

    @NonNull
    public List<Entry> getActionChips() {
        return mActionChips;
    }

    @NonNull
    public List<AuthenticationEntry> getAuthenticationEntries() {
        return mAuthenticationEntries;
    }

    @Nullable
    public Entry getRemoteEntry() {
        return mRemoteEntry;
    }

    private GetCredentialProviderData(@NonNull Parcel in) {
        super(in);
        if (Flags.sizeBasedParcelingEnabled()) {
            // The writer chose the transfer format at runtime based on payload size, so it wrote a
            // discriminator telling us how to read the entries back.
            boolean useParceledListSlice = in.readBoolean();
            if (useParceledListSlice) {
                ParceledListSlice<Entry> credentialEntriesSlice =
                        in.readTypedObject(ParceledListSlice.CREATOR);
                mCredentialEntries = credentialEntriesSlice.getList();

                ParceledListSlice<Entry> actionChipsSlice =
                        in.readTypedObject(ParceledListSlice.CREATOR);
                mActionChips = actionChipsSlice.getList();

                ParceledListSlice<AuthenticationEntry> authenticationEntriesSlice =
                        in.readTypedObject(ParceledListSlice.CREATOR);
                mAuthenticationEntries = authenticationEntriesSlice.getList();
            } else {
                List<Entry> credentialEntries = new ArrayList<>();
                in.readTypedList(credentialEntries, Entry.CREATOR);
                mCredentialEntries = credentialEntries;

                List<Entry> actionChips = new ArrayList<>();
                in.readTypedList(actionChips, Entry.CREATOR);
                mActionChips = actionChips;

                List<AuthenticationEntry> authenticationEntries = new ArrayList<>();
                in.readTypedList(authenticationEntries, AuthenticationEntry.CREATOR);
                mAuthenticationEntries = authenticationEntries;
            }
        } else {
            ParceledListSlice<Entry> credentialEntriesSlice =
                    in.readTypedObject(ParceledListSlice.CREATOR);
            mCredentialEntries = credentialEntriesSlice.getList();

            ParceledListSlice<Entry> actionChipsSlice =
                    in.readTypedObject(ParceledListSlice.CREATOR);
            mActionChips = actionChipsSlice.getList();

            ParceledListSlice<AuthenticationEntry> authenticationEntriesSlice =
                    in.readTypedObject(ParceledListSlice.CREATOR);
            mAuthenticationEntries = authenticationEntriesSlice.getList();
        }
        AnnotationValidations.validate(NonNull.class, null, mCredentialEntries);
        AnnotationValidations.validate(NonNull.class, null, mActionChips);
        AnnotationValidations.validate(NonNull.class, null, mAuthenticationEntries);
        Entry remoteEntry = in.readTypedObject(Entry.CREATOR);
        mRemoteEntry = remoteEntry;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        super.writeToParcel(dest, flags);
        if (Flags.sizeBasedParcelingEnabled()) {
            int totalSizeBytes =
                    measureTypedListSizeBytes(mCredentialEntries)
                            + measureTypedListSizeBytes(mActionChips)
                            + measureTypedListSizeBytes(mAuthenticationEntries);
            boolean useParceledListSlice =
                    totalSizeBytes > PARCELED_LIST_SLICE_SIZE_THRESHOLD_BYTES;
            // Write a discriminator first so the reader can pick the matching read path.
            dest.writeBoolean(useParceledListSlice);
            if (useParceledListSlice) {
                dest.writeTypedObject(new ParceledListSlice<>(mCredentialEntries), flags);
                dest.writeTypedObject(new ParceledListSlice<>(mActionChips), flags);
                dest.writeTypedObject(new ParceledListSlice<>(mAuthenticationEntries), flags);
            } else {
                dest.writeTypedList(mCredentialEntries);
                dest.writeTypedList(mActionChips);
                dest.writeTypedList(mAuthenticationEntries);
            }
        } else {
            dest.writeTypedObject(new ParceledListSlice<>(mCredentialEntries), flags);
            dest.writeTypedObject(new ParceledListSlice<>(mActionChips), flags);
            dest.writeTypedObject(new ParceledListSlice<>(mAuthenticationEntries), flags);
        }
        dest.writeTypedObject(mRemoteEntry, flags);
    }

    /**
     * Returns the serialized size, in bytes, of {@code list} when written via
     * {@link Parcel#writeTypedList(List)}. Used to decide whether the combined payload is large
     * enough to warrant chunked {@link ParceledListSlice} transfer.
     */
    private static int measureTypedListSizeBytes(@NonNull List<? extends Parcelable> list) {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeTypedList(list);
            return parcel.dataSize();
        } finally {
            parcel.recycle();
        }
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final @NonNull Creator<GetCredentialProviderData> CREATOR =
            new Creator<GetCredentialProviderData>() {
                @Override
                public GetCredentialProviderData createFromParcel(@NonNull Parcel in) {
                    return new GetCredentialProviderData(in);
                }

                @Override
                public GetCredentialProviderData[] newArray(int size) {
                    return new GetCredentialProviderData[size];
                }
            };

    /**
     * Builder for {@link GetCredentialProviderData}.
     */
    @TestApi
    @FlaggedApi(FLAG_CONFIGURABLE_SELECTOR_UI_ENABLED)
    public static final class Builder {
        @NonNull
        private String mProviderFlattenedComponentName;
        @NonNull
        private List<Entry> mCredentialEntries = new ArrayList<>();
        @NonNull
        private List<Entry> mActionChips = new ArrayList<>();
        @NonNull
        private List<AuthenticationEntry> mAuthenticationEntries = new ArrayList<>();
        @Nullable
        private Entry mRemoteEntry = null;

        /** Constructor with required properties. */
        public Builder(@NonNull String providerFlattenedComponentName) {
            mProviderFlattenedComponentName = providerFlattenedComponentName;
        }

        /** Sets the list of save / get credential entries to be displayed to the user. */
        @NonNull
        public Builder setCredentialEntries(@NonNull List<Entry> credentialEntries) {
            mCredentialEntries = credentialEntries;
            return this;
        }

        /** Sets the list of action chips to be displayed to the user. */
        @NonNull
        public Builder setActionChips(@NonNull List<Entry> actionChips) {
            mActionChips = actionChips;
            return this;
        }

        /** Sets the authentication entry to be displayed to the user. */
        @NonNull
        public Builder setAuthenticationEntries(
                @NonNull List<AuthenticationEntry> authenticationEntry) {
            mAuthenticationEntries = authenticationEntry;
            return this;
        }

        /** Sets the remote entry to be displayed to the user. */
        @NonNull
        public Builder setRemoteEntry(@Nullable Entry remoteEntry) {
            mRemoteEntry = remoteEntry;
            return this;
        }

        /** Builds a {@link GetCredentialProviderData}. */
        @NonNull
        public GetCredentialProviderData build() {
            return new GetCredentialProviderData(mProviderFlattenedComponentName,
                    mCredentialEntries, mActionChips, mAuthenticationEntries, mRemoteEntry);
        }
    }
}
