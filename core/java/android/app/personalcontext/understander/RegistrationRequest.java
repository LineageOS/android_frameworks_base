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

package android.app.personalcontext.understander;

import static android.annotation.SystemApi.Client.PRIVILEGED_APPS;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.content.ComponentName;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.ResultReceiver;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;

import java.util.Objects;

/**
 * Request to register a personal context understander. {@link RegistrationRequest} is passed to
 * the registration activity in the understander's package that implements
 * {@link PersonalContextManager#ACTION_LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO} in the
 * {@link PersonalContextManager#EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO_REQUEST} extra.
 * It is used in formulating the response to the registration request. If no such activity is
 * specified in the manifest, the registration flow will automatically continue to the system
 * prompt for user consent.
 *
 * @see ContextUnderstanderService
 */
@SystemApi(client = PRIVILEGED_APPS)
@FlaggedApi(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
public final class RegistrationRequest implements Parcelable {

    @NonNull private final ComponentName mComponentName;
    private final @PersonalContextManager.UnderstanderType int mType;
    @NonNull private final ResultReceiver mResultReceiver;

    @Hide
    public RegistrationRequest(
            @NonNull ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type,
            @NonNull ResultReceiver resultReceiver) {
        mComponentName = Objects.requireNonNull(componentName);
        mType = type;
        mResultReceiver = Objects.requireNonNull(resultReceiver);
    }

    /**
     * Returns the ComponentName of the understander to be registered.
     */
    @NonNull
    public ComponentName getComponentName() {
        return mComponentName;
    }

    /**
     * Returns the type of the understander to be registered.
     */
    @Hide
    public @PersonalContextManager.UnderstanderType int getType() {
        return mType;
    }

    /**
     * Returns the {@link ResultReceiver} to return the response.
     */
    @Hide
    @NonNull
    public ResultReceiver getResultReceiver() {
        return mResultReceiver;
    }

    private RegistrationRequest(@NonNull Parcel in) {
        mComponentName = ComponentName.readFromParcel(in);
        mType = in.readInt();
        mResultReceiver = ResultReceiver.CREATOR.createFromParcel(in);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        ComponentName.writeToParcel(mComponentName, dest);
        dest.writeInt(mType);
        mResultReceiver.writeToParcel(dest, flags);
    }

    @NonNull
    public static final Parcelable.Creator<RegistrationRequest> CREATOR =
            new Parcelable.Creator<>() {
                @Override
                public RegistrationRequest createFromParcel(Parcel in) {
                    return new RegistrationRequest(in);
                }

                @Override
                public RegistrationRequest[] newArray(int size) {
                    return new RegistrationRequest[size];
                }
            };
}
